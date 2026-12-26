'use strict'
/* drawork-install.js —— 这一台手机上「装一个当库用的纯 JS 包」的那一段真实现。
 *
 * 它跑在随包那颗真 Node 里（Javet 内嵌，V8 + libnode），由 App 那一侧把一段写死的 job 递进来，
 * 它只做四件事，而且只准做这四件：
 *   1) 核对 tarball 的 sha512（registry 元数据里那份 `dist.integrity`）；
 *   2) 解 gzip + 解 tar（ustar / GNU longname / PAX 三种扩展都读），把 `package/` 那一截摊平写进目标目录；
 *   3) `require()` 那个入口，把「真的加载得起来、导出的长什么样」量出来；
 *   4) 回一句 JSON（成与不成都是真话），由 App 那一侧翻成给人看的那一句。
 *
 * 三条边界（写在这儿，闸脚本逐条钉）：
 *  · **一个字都不 exec**：不 require('child_process')、不 spawn、不 fork —— Android 10 起写与执行不能在同一处，
 *    下载来的东西在这台手机上没有合法的可执行落点。带命令行入口（package.json 里有 bin）的那一类
 *    在这台手机上**装不成**，这一份照实回 HAS_BIN，不假装装上。
 *  · **一条生命周期脚本都不跑**：preinstall / install / postinstall 全不执行（与电脑端那条白名单通道同一口径）。
 *    量到了就在回执里写明「有这几条，但在这台手机上没跑」。
 *  · **只走随包 Node 自己带的那几件**：fs / path / zlib / crypto。没有 npm，也没有网络 ——
 *    取哪一团字节是 App 那一侧经过白名单源与对账码之后交给它的。
 */
const fs = require('fs')
const path = require('path')
const zlib = require('zlib')
const crypto = require('crypto')

const MAX_FILES = 4000          // 一个库里最多收这么多文件（超了照实说没收完，不硬摊）
const MAX_FILE_BYTES = 32 * 1024 * 1024

function bad(code, msg, extra) {
  const o = Object.assign({ ok: false, code: code, error: String(msg || '').slice(0, 400) }, extra || {})
  return JSON.stringify(o)
}
function good(o) { return JSON.stringify(Object.assign({ ok: true, code: 'OK' }, o)) }

/* ── tar：512 字节一头，块内容按 size 向上取整到 512 ─────────────────────────
 * typeflag：0/'\0' 普通文件 · 5 目录 · 2 符号链接（这里不收，照实说）·
 *           L GNU 长名（下一条的名字在这里）· x/g PAX（path= 在块里）
 */
function octal(b, off, len) {
  let s = ''
  for (let i = off; i < off + len; i++) { const c = b[i]; if (c === 0 || c === 0x20) break; s += String.fromCharCode(c) }
  const n = parseInt(s, 8)
  return isNaN(n) ? -1 : n
}
function str(b, off, len) {
  let s = ''
  for (let i = off; i < off + len; i++) { const c = b[i]; if (c === 0) break; s += String.fromCharCode(c) }
  return s
}
function headerOk(b, off) {
  const want = octal(b, off + 148, 8)
  if (want < 0) return false
  // 校验和那 8 个字节在求和时按空格算（tar 的规矩），其余字节原样
  let chk = 0
  for (let i = 0; i < 512; i++) chk += (i >= 148 && i < 156) ? 0x20 : b[off + i]
  return chk === want
}
function paxPath(block) {
  // PAX 头：`<len> <key>=<value>\n` 一串，取最后一个 path=
  const txt = block.toString('utf8')
  let out = ''
  const re = /(?:^|\n)\d+ path=([^\n]*)/g
  let m
  while ((m = re.exec(txt)) !== null) out = m[1]
  return out
}
function untar(buf) {
  const files = []
  let off = 0, pendingName = '', dirs = 0, links = 0, skipped = 0
  while (off + 512 <= buf.length) {
    let blank = true
    for (let i = 0; i < 512; i++) if (buf[off + i] !== 0) { blank = false; break }
    if (blank) { off += 512; continue }
    if (!headerOk(buf, off)) throw new Error('tar 第 ' + off + ' 字节那头校验不过（这份 tarball 不像真的）')
    let name = str(buf, off, 100)
    const prefix = str(buf, off + 345, 155)
    if (prefix) name = prefix + '/' + name
    const size = Math.max(0, octal(buf, off + 124, 12))
    const flag = String.fromCharCode(buf[off + 156] || 0x30)
    const dataOff = off + 512
    const blocks = Math.ceil(size / 512)
    if (flag === 'L') { pendingName = buf.slice(dataOff, dataOff + size).toString('utf8').replace(/\0+$/, ''); off = dataOff + blocks * 512; continue }
    if (flag === 'x' || flag === 'g') {
      const p = paxPath(buf.slice(dataOff, dataOff + size))
      if (p) pendingName = p
      off = dataOff + blocks * 512
      continue
    }
    if (pendingName) { name = pendingName; pendingName = '' }
    if (flag === '5') { dirs++; off = dataOff + blocks * 512; continue }
    if (flag === '2' || flag === '1') { links++; off = dataOff + blocks * 512; continue }   // 符号/硬链接：这台手机上不收，回执里写明
    if (size > MAX_FILE_BYTES) { skipped++; off = dataOff + blocks * 512; continue }
    if (files.length < MAX_FILES) files.push({ name: name, data: buf.slice(dataOff, dataOff + size) })
    else skipped++
    off = dataOff + blocks * 512
  }
  return { files: files, dirs: dirs, links: links, skipped: skipped }
}

/* 只把 `package/` 那一截摊平；路径穿越（.. / 绝对）一个都不落 */
function stripPkg(name) {
  if (name.startsWith('package/')) return name.slice(8)
  if (name === 'package') return ''
  return null
}
function safeRel(rel) {
  if (!rel) return false
  if (rel.startsWith('/') || /^[a-zA-Z]:/.test(rel)) return false
  return !rel.split('/').some((p) => p === '..' )
}

function sha512Base64(buf) { return 'sha512-' + crypto.createHash('sha512').update(buf).digest('base64') }
function sha1Hex(buf) { return crypto.createHash('sha1').update(buf).digest('hex') }

/* 入口解析：job.entry -> package.json 的 main -> exports['.'] -> module -> index.js/.cjs/.mjs */
function pickExportTarget(node) {
  if (!node) return ''
  if (typeof node === 'string') return node
  if (typeof node === 'object') {
    for (const k of ['require', 'node', 'default', 'import']) {
      if (node[k]) {
        const hit = pickExportTarget(node[k])
        if (hit) return hit
      }
    }
  }
  return ''
}

function resolveEntry(dir, job) {
  const pkg = JSON.parse(fs.readFileSync(path.join(dir, 'package.json'), 'utf8'))
  const want = String(job.entry || '').trim().replace(/^\.\//, '')
  if (want) {
    const p = path.join(dir, want)
    if (fs.existsSync(p) && fs.statSync(p).isFile()) return { file: p, from: 'entry', pkg: pkg }
    return { error: 'NO_ENTRY', msg: '这个包里找不到说的那个入口：' + want, pkg: pkg }
  }
  const cands = []
  const main = String(pkg.main || '').trim().replace(/^\.\//, '')
  if (main) cands.push({ rel: main, from: 'package.json main' })
  const exp = pkg.exports
  if (typeof exp === 'string') {
    cands.push({ rel: exp.replace(/^\.\//, ''), from: 'package.json exports' })
  } else if (exp && typeof exp === 'object') {
    const rootExp = exp['.'] ? pickExportTarget(exp['.']) : pickExportTarget(exp)
    if (rootExp) cands.push({ rel: rootExp.replace(/^\.\//, ''), from: 'package.json exports' })
  }
  if (pkg.module) cands.push({ rel: String(pkg.module).trim().replace(/^\.\//, ''), from: 'package.json module' })
  for (const fallback of ['index.js', 'index.cjs', 'index.mjs']) {
    cands.push({ rel: fallback, from: fallback })
  }
  for (const item of cands) {
    if (!item.rel) continue
    const p = path.join(dir, item.rel)
    if (fs.existsSync(p) && fs.statSync(p).isFile()) return { file: p, from: item.from, pkg: pkg }
    if (fs.existsSync(p + '.js') && fs.statSync(p + '.js').isFile()) return { file: p + '.js', from: item.from, pkg: pkg }
    if (fs.existsSync(path.join(p, 'index.js')) && fs.statSync(path.join(p, 'index.js')).isFile()) {
      return { file: path.join(p, 'index.js'), from: item.from, pkg: pkg }
    }
  }
  return { error: 'NO_ENTRY', msg: '这个包没写入口（package.json 里没有可用的 main / exports / index.js）', pkg: pkg }
}

function install(job) {
  try {
    if (!job || typeof job !== 'object') return bad('BAD_JOB', '没拿到要装的那一份')
    const tb = String(job.tarball || '')
    const destRoot = String(job.dest || '')
    if (!tb || !destRoot) return bad('BAD_JOB', '要装的团与放哪儿都得给')
    if (!fs.existsSync(tb)) return bad('NO_TARBALL', '那一团 tarball 不在本机：' + path.basename(tb))

    const raw = fs.readFileSync(tb)
    const integrity = String(job.integrity || '').trim()
    const shasum = String(job.shasum || '').trim()
    if (!integrity && !shasum) {
      return bad('INTEGRITY', '缺少 integrity / shasum 校验值，拒绝安装未签名验证的压缩包')
    }
    if (integrity) {
      const got = sha512Base64(raw)
      if (got !== integrity) return bad('INTEGRITY', '这团字节的 sha512 与那份清单对不上（拿到的 ' +
        got.slice(0, 20) + '… ≠ 清单上的 ' + integrity.slice(0, 20) + '…），这份不装')
    }
    if (shasum) {
      const got = sha1Hex(raw)
      if (got !== shasum) return bad('INTEGRITY', '这团字节的 sha1 与那份清单对不上（' + got + ' ≠ ' + shasum + '），这份不装')
    }

    let tar
    try { tar = zlib.gunzipSync(raw, { maxOutputLength: 64 * 1024 * 1024 }) } catch (e) { return bad('UNTAR', '这团东西解不开 gzip 或超出 64MB 安全上限：' + e.message) }
    let got
    try { got = untar(tar) } catch (e) { return bad('UNTAR', e.message) }
    if (!got.files.length) return bad('UNTAR', '这份 tarball 里一个文件都没有')

    const pkgName = String(job.pkg || path.basename(tb).replace(/\.tgz$/, '')).trim()
    if (!/^@?[a-z0-9._-]+(?:\/[a-z0-9._-]+)?$/i.test(pkgName) || pkgName.includes('..')) {
      return bad('BAD_JOB', '非法包名路径：' + pkgName)
    }
    const dir = path.resolve(destRoot, pkgName)
    const rootResolved = path.resolve(destRoot)
    if (dir !== rootResolved && !dir.startsWith(rootResolved + path.sep)) {
      return bad('BAD_JOB', '目标安装路径越界：' + pkgName)
    }
    fs.mkdirSync(dir, { recursive: true })
    let wrote = 0, bytes = 0, refused = 0
    for (const f of got.files) {
      const rel = stripPkg(f.name)
      if (rel === null) { refused++; continue }          // 不是 package/ 那一截的：不落地（不猜）
      if (!rel || !safeRel(rel)) { refused++; continue }
      const out = path.join(dir, rel)
      fs.mkdirSync(path.dirname(out), { recursive: true })
      fs.writeFileSync(out, f.data)
      wrote++; bytes += f.data.length
    }
    if (!fs.existsSync(path.join(dir, 'package.json'))) return bad('UNTAR', '解出来的那一份里没有 package.json，这不像一个包')

    const r = resolveEntry(dir, job)
    if (r.error) return bad(r.error, r.msg, { files: wrote, bytes: bytes, dir: dir })
    const pkg = r.pkg
    const bin = pkg.bin ? (typeof pkg.bin === 'string' ? [String(pkg.name || '')] : Object.keys(pkg.bin)) : []
    if (bin.length && job.lib !== true) {
      // 与电脑端那一条同一句话：有命令行入口、又没说明是当库用的 —— 不猜入口，照实说装不了
      return bad('HAS_BIN', '这个带命令行入口（bin: ' + bin.join('、') + '），这台手机上跑不了那种程序：' +
        '下载来的文件系统不许执行。要的是它的库那一面就得写 lib:true 与 entry。',
        { files: wrote, bytes: bytes, dir: dir, bin: bin })
    }
    const scripts = Object.keys(pkg.scripts || {}).filter((k) => /^(pre)?install$|^postinstall$/.test(k))

    // 静态入口校验：安装阶段绝不执行第三方顶层代码（避免 require() 在宿主 Node isolate 中提前跑不可信代码）
    let reqType = 'static-verified', keys = [], loadErr = ''
    if (job.verifyRequire !== false) {
      try {
        const st = fs.statSync(r.file)
        if (!st.isFile() || st.size <= 0) {
          loadErr = 'entry file missing or empty'
        } else {
          const src = fs.readFileSync(r.file, 'utf8').slice(0, 65536)
          const expMatches = src.match(/(?:exports\.([A-Za-z0-9_$]+)|export\s+(?:async\s+)?(?:function|const|let|var|class)\s+([A-Za-z0-9_$]+))/g) || []
          keys = Array.from(new Set(expMatches.map((m) => m.split(/[\s.]+/).pop()).filter(Boolean))).slice(0, 24)
        }
      } catch (e) {
        loadErr = String((e && e.message) || e).slice(0, 300)
      }
      if (loadErr) return bad('REQUIRE_FAIL', '入口文件静态校验失败：' + loadErr,
        { files: wrote, bytes: bytes, dir: dir, entry: path.relative(dir, r.file).split(path.sep).join('/'), bin: bin })
    }

    return good({
      name: String(pkg.name || pkgName), version: String(pkg.version || ''),
      dir: dir, entry: path.relative(dir, r.file).split(path.sep).join('/'), entryFrom: r.from,
      files: wrote, bytes: bytes, refused: refused, links: got.links, skipped: got.skipped,
      bin: bin, scripts: scripts, scriptsRun: false,
      integrity: integrity || sha512Base64(raw), tarballBytes: raw.length,
      requireType: reqType, exports: keys,
      pure: !/\.wasm$|\.node$/.test(fs.readdirSync(dir).join(' '))
    })
  } catch (e) {
    return bad('CRASH', String((e && e.message) || e))
  }
}

module.exports = { install: install, untar: untar, gunzip: zlib.gunzipSync }
