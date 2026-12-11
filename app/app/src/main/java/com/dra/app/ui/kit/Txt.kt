package com.dra.app.ui.kit

import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit

/**
 * 一层极薄的文字包装，只做一件事：**绕开 material3.Text 的重载解析**。
 *
 * 为什么需要它：这一版样式全部来自 [com.dra.app.ui.T]，而 material3.Text 有 8 个重载
 * （String / AnnotatedString × 带不带 style）。在 lambda 嵌套 + if 表达式 + copy(...)
 * 的组合下，编译器偶尔会解析到错误的重载并整体失败，报「None of the following candidates
 * is applicable」，真正原因看不出来。这里只留一个有明确签名的函数。
 *
 * 参数名刻意叫 [value] 而不是 [text]：`text` 在很多模型类里是方法名（Todo.text() 之类），
 * 用同名参数会在命名参数写法下把调用处引到别处去 —— 这个坑真踩过。
 */
@Composable
fun Txt(
    value: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
) {
    var s = style
    if (color != Color.Unspecified) s = s.copy(color = color)
    if (fontSize != TextUnit.Unspecified) s = s.copy(fontSize = fontSize)
    BasicText(
        text = value,
        modifier = modifier,
        style = s,
        maxLines = maxLines,
        overflow = overflow,
        softWrap = softWrap,
    )
}