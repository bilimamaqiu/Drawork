package com.dra.app.ui.kit

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Hand-crafted SVG vector icon system for Drawork Mobile.
 *
 * Uses sculpted 24x24 SVG path geometry with optional dual-tone translucent inner fills (`f`)
 * so `Icon(tint = ...)` automatically produces crisp two-tone Warm Paper artwork alongside
 * authentic platform brand SVGs for TikTok, Instagram, YouTube, Bilibili, and X.
 */
object Lu {

    // ── Core Navigation & Chrome (Redesigned Bespoke SVGs) ────────────────────
    val Menu: ImageVector by lazy { icon("svg-menu") {
        s("M4.5 7.5H19.5")
        s("M4.5 12H15.5")
        s("M4.5 16.5H12")
    } }

    val ArrowLeft: ImageVector by lazy { icon("svg-arrow-left") {
        s("M19 12H5.5")
        s("M11.5 6L5.5 12L11.5 18")
    } }

    val Plus: ImageVector by lazy { icon("svg-plus") {
        s("M12 5V19")
        s("M5 12H19")
    } }

    val X: ImageVector by lazy { icon("svg-x") {
        s("M6.5 6.5L17.5 17.5")
        s("M17.5 6.5L6.5 17.5")
    } }

    val ChevronRight: ImageVector by lazy { icon("svg-chevron-right") {
        s("M9.5 6.5L15 12L9.5 17.5")
    } }

    val ChevronDown: ImageVector by lazy { icon("svg-chevron-down") {
        s("M6.5 9.5L12 15L17.5 9.5")
    } }

    val Ellipsis: ImageVector by lazy { icon("svg-ellipsis") {
        fill("M6 12A1.5 1.5 0 1 0 9 12A1.5 1.5 0 1 0 6 12Z", 0.9f)
        fill("M10.5 12A1.5 1.5 0 1 0 13.5 12A1.5 1.5 0 1 0 10.5 12Z", 0.9f)
        fill("M15 12A1.5 1.5 0 1 0 18 12A1.5 1.5 0 1 0 15 12Z", 0.9f)
    } }

    // Sculpted dual-tone organic chat bubble for Sessions tab
    val MessageCircleQuestion: ImageVector by lazy { icon("svg-chat-bubble") {
        fill("M4 7.5C4 5.3 5.8 3.5 8 3.5H16C18.2 3.5 20 5.3 20 7.5V14C20 16.2 18.2 18 16 18H9.8L5.2 21V17.4C4.4 16.6 4 15.4 4 14V7.5Z", 0.14f)
        s("M4 7.5C4 5.3 5.8 3.5 8 3.5H16C18.2 3.5 20 5.3 20 7.5V14C20 16.2 18.2 18 16 18H9.8L5.2 21V17.4C4.4 16.6 4 15.4 4 14V7.5Z")
        s("M8.8 9.5H15.2")
        s("M8.8 13H12.8")
    } }

    // Sculpted orbital 4-point node for DraAgent tab
    val MuseOrb: ImageVector by lazy { icon("svg-muse-orb") {
        fill("M12 4.5C13 9.2 14.8 11 19.5 12C14.8 13 13 14.8 12 19.5C11 14.8 9.2 13 4.5 12C9.2 11 11 9.2 12 4.5Z", 0.2f)
        s("M12 4.5C13 9.2 14.8 11 19.5 12C14.8 13 13 14.8 12 19.5C11 14.8 9.2 13 4.5 12C9.2 11 11 9.2 12 4.5Z")
        fill("M16.8 5.2A1.2 1.2 0 1 0 19.2 5.2A1.2 1.2 0 1 0 16.8 5.2Z", 0.9f)
        s("M5.5 17.5C6.2 18.8 7.5 19.8 9 20.2")
    } }

    // Hand-drawn dual-tone Drawork Ribbon-D logo matching sibling TabBar & UI icons
    val DraLogo: ImageVector by lazy { icon("svg-dra-logo") {
        fill("M6 5.2C6 4.54 6.54 4 7.2 4H12.3C16.7 4 19.5 7.2 19.5 12C19.5 16.8 16.7 20 12.3 20H7.2C6.54 20 6 19.46 6 18.8V5.2Z", 0.16f)
        s("M6 5.2C6 4.54 6.54 4 7.2 4H12.3C16.7 4 19.5 7.2 19.5 12C19.5 16.8 16.7 20 12.3 20H7.2C6.54 20 6 19.46 6 18.8V5.2Z")
        s("M9.7 8.1H12.1C14.3 8.1 15.6 9.6 15.6 12C15.6 14.4 14.3 15.9 12.1 15.9H9.7V8.1Z")
        s("M6.2 14.2C7.8 14.2 9.1 13.3 9.7 11.8")
    } }

    // Precision rounded checklist squircle for Tasks tab
    val SquareCheck: ImageVector by lazy { icon("svg-tasks-check") {
        fill("M4 6.5C4 4.8 5.3 3.5 7 3.5H17C18.7 3.5 20 4.8 20 6.5V17.5C20 19.2 18.7 20.5 17 20.5H7C5.3 20.5 4 19.2 4 17.5V6.5Z", 0.14f)
        s("M4 6.5C4 4.8 5.3 3.5 7 3.5H17C18.7 3.5 20 4.8 20 6.5V17.5C20 19.2 18.7 20.5 17 20.5H7C5.3 20.5 4 19.2 4 17.5V6.5Z")
        s("M8.2 12.2L10.8 14.8L16 9.5")
    } }

    // Sculpted 4-node bento grid for Capabilities tab
    val Blocks: ImageVector by lazy { icon("svg-caps-bento") {
        fill("M4 4H10.5V10.5H4Z", 0.16f)
        fill("M13.5 13.5H20V20H13.5Z", 0.16f)
        s("M4 5.5A1.5 1.5 0 0 1 5.5 4H9A1.5 1.5 0 0 1 10.5 5.5V9A1.5 1.5 0 0 1 9 10.5H5.5A1.5 1.5 0 0 1 4 9V5.5Z")
        s("M13.5 5.5A1.5 1.5 0 0 1 15 4H18.5A1.5 1.5 0 0 1 20 5.5V9A1.5 1.5 0 0 1 18.5 10.5H15A1.5 1.5 0 0 1 13.5 9V5.5Z")
        s("M4 15A1.5 1.5 0 0 1 5.5 13.5H9A1.5 1.5 0 0 1 10.5 15V18.5A1.5 1.5 0 0 1 9 20H5.5A1.5 1.5 0 0 1 4 18.5V15Z")
        s("M13.5 15A1.5 1.5 0 0 1 15 13.5H18.5A1.5 1.5 0 0 1 20 15V18.5A1.5 1.5 0 0 1 18.5 20H15A1.5 1.5 0 0 1 13.5 18.5V15Z")
    } }

    val Settings: ImageVector by lazy { icon("svg-settings") {
        fill("M9 12A3 3 0 1 0 15 12A3 3 0 1 0 9 12Z", 0.16f)
        s("""M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2z""")
        s("M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0")
    } }

    val Send: ImageVector by lazy { icon("svg-send-jet") {
        s("M20.5 3.5L10.5 13.5")
        s("M20.5 3.5L14 20.5L10.3 13.7L3.5 10L20.5 3.5Z")
    } }

    val ArrowUp: ImageVector by lazy { icon("svg-arrow-up") {
        s("M12 19V5")
        s("M6 11L12 5L18 11")
    } }

    val Square: ImageVector by lazy { icon("svg-stop-square") {
        fill("M6 6H18V18H6Z", 0.25f)
        s("M6 7.5A1.5 1.5 0 0 1 7.5 6H16.5A1.5 1.5 0 0 1 18 7.5V16.5A1.5 1.5 0 0 1 16.5 18H7.5A1.5 1.5 0 0 1 6 16.5V7.5Z")
    } }

    val CircleDot: ImageVector by lazy { icon("svg-circle-dot") {
        s("M3 12A9 9 0 1 0 21 12A9 9 0 1 0 3 12Z")
        fill("M10 12A2 2 0 1 0 14 12A2 2 0 1 0 10 12Z", 0.9f)
    } }

    val Copy: ImageVector by lazy { icon("svg-copy") {
        fill("M9.5 8.5H19V19.5H9.5Z", 0.14f)
        s("M9.5 8.5H19A1.5 1.5 0 0 1 20.5 10V19A1.5 1.5 0 0 1 19 20.5H11A1.5 1.5 0 0 1 9.5 19V8.5Z")
        s("M5 15.5H4.5A1.5 1.5 0 0 1 3 14V5A1.5 1.5 0 0 1 4.5 3.5H13.5A1.5 1.5 0 0 1 15 5V5.5")
    } }

    val Check: ImageVector by lazy { icon("svg-check") {
        s("M5 12.5L9.8 17.3L19.5 7")
    } }

    val Activity: ImageVector by lazy { icon("svg-activity") {
        s("M2.5 12H6.5L9.2 4.5L14.8 19.5L17.5 12H21.5")
    } }

    val LoaderCircle: ImageVector by lazy { icon("svg-loader") {
        s("M21 12A9 9 0 1 1 14.8 3.4")
    } }

    val RefreshCw: ImageVector by lazy { icon("svg-refresh") {
        s("M3.5 12A8.5 8.5 0 0 1 18.2 6.2L20.5 8.5")
        s("M20.5 4V8.5H16")
        s("M20.5 12A8.5 8.5 0 0 1 5.8 17.8L3.5 15.5")
        s("M3.5 20V15.5H8")
    } }

    val Play: ImageVector by lazy { icon("svg-play") {
        fill("M7 4.5L19 12L7 19.5Z", 0.2f)
        s("M7 4.5L19 12L7 19.5V4.5Z")
    } }

    val CircleStop: ImageVector by lazy { icon("svg-circle-stop") {
        fill("M3 12A9 9 0 1 0 21 12A9 9 0 1 0 3 12Z", 0.14f)
        s("M3 12A9 9 0 1 0 21 12A9 9 0 1 0 3 12Z")
        s("M9.5 9.5H14.5V14.5H9.5Z")
    } }

    val Zap: ImageVector by lazy { icon("svg-zap") {
        fill("M13 2.5L4.5 13.5H11.5L10.5 21.5L19.5 10.5H12.5L13 2.5Z", 0.16f)
        s("M13 2.5L4.5 13.5H11.5L10.5 21.5L19.5 10.5H12.5L13 2.5Z")
    } }

    val Sparkles: ImageVector by lazy { icon("svg-sparkles") {
        fill("M12 3L13.9 8.6L19.5 10.5L13.9 12.4L12 18L10.1 12.4L4.5 10.5L10.1 8.6Z", 0.16f)
        s("M12 3L13.9 8.6L19.5 10.5L13.9 12.4L12 18L10.1 12.4L4.5 10.5L10.1 8.6Z")
        s("M18.5 15.5V19.5")
        s("M16.5 17.5H20.5")
    } }

    val Target: ImageVector by lazy { icon("svg-target") {
        s("M3 12A9 9 0 1 0 21 12A9 9 0 1 0 3 12Z")
        s("M7 12A5 5 0 1 0 17 12A5 5 0 1 0 7 12Z")
        fill("M10.5 12A1.5 1.5 0 1 0 13.5 12A1.5 1.5 0 1 0 10.5 12Z", 0.85f)
    } }

    val Gauge: ImageVector by lazy { icon("svg-gauge") {
        s("M4.2 18.5A9 9 0 1 1 19.8 18.5")
        s("M12 13.5L16 9.5")
        fill("M10.5 13.5A1.5 1.5 0 1 0 13.5 13.5A1.5 1.5 0 1 0 10.5 13.5Z", 0.25f)
    } }

    val FileText: ImageVector by lazy { icon("svg-file-text") {
        fill("M6 3H14.5L19 7.5V19.5A1.5 1.5 0 0 1 17.5 21H6.5A1.5 1.5 0 0 1 5 19.5V4.5A1.5 1.5 0 0 1 6.5 3Z", 0.12f)
        s("M14 3H6.5A1.5 1.5 0 0 0 5 4.5V19.5A1.5 1.5 0 0 0 6.5 21H17.5A1.5 1.5 0 0 0 19 19.5V8Z")
        s("M14 3V8H19")
        s("M8.5 12.5H15.5")
        s("M8.5 16.5H13.5")
    } }

    val FileCode: ImageVector by lazy { icon("svg-file-code") {
        fill("M14 3H6.5A1.5 1.5 0 0 0 5 4.5V19.5A1.5 1.5 0 0 0 6.5 21H17.5A1.5 1.5 0 0 0 19 19.5V8Z", 0.12f)
        s("M14 3H6.5A1.5 1.5 0 0 0 5 4.5V19.5A1.5 1.5 0 0 0 6.5 21H17.5A1.5 1.5 0 0 0 19 19.5V8Z")
        s("M10 13L8 15L10 17")
        s("M14 13L16 15L14 17")
    } }

    val FileQuestion: ImageVector by lazy { icon("svg-file-q") {
        s("M14 3H6.5A1.5 1.5 0 0 0 5 4.5V19.5A1.5 1.5 0 0 0 6.5 21H17.5A1.5 1.5 0 0 0 19 19.5V8Z")
        s("M9.5 10.5A2.5 2.5 0 0 1 14.5 10.5C14.5 12.2 12 12.8 12 14.2")
        s("M12 17.5H12.01")
    } }

    val Folder: ImageVector by lazy { icon("svg-folder") {
        fill("M3 6.5A1.5 1.5 0 0 1 4.5 5H9.2L11 7.2H19.5A1.5 1.5 0 0 1 21 8.7V18.5A1.5 1.5 0 0 1 19.5 20H4.5A1.5 1.5 0 0 1 3 18.5V6.5Z", 0.14f)
        s("M3 6.5A1.5 1.5 0 0 1 4.5 5H9.2L11 7.2H19.5A1.5 1.5 0 0 1 21 8.7V18.5A1.5 1.5 0 0 1 19.5 20H4.5A1.5 1.5 0 0 1 3 18.5V6.5Z")
    } }

    val FolderOpen: ImageVector by lazy { icon("svg-folder-open") {
        fill("M3 7A2 2 0 0 1 5 5H9.5L11.5 7.5H19A2 2 0 0 1 21 9.5V18A2 2 0 0 1 19 20H5A2 2 0 0 1 3 18V7Z", 0.14f)
        s("M3 7A2 2 0 0 1 5 5H9.5L11.5 7.5H19A2 2 0 0 1 21 9.5V10.5H8A2 2 0 0 0 6.1 11.9L4 18")
        s("M4 18.5A1.5 1.5 0 0 0 5.5 20H18.2A2 2 0 0 0 20.1 18.5L21.5 12.5A1.5 1.5 0 0 0 20 10.5H8.2")
    } }

    val FolderPlus: ImageVector by lazy { icon("svg-folder-plus") {
        s("M3 6.5A1.5 1.5 0 0 1 4.5 5H9.2L11 7.2H19.5A1.5 1.5 0 0 1 21 8.7V18.5A1.5 1.5 0 0 1 19.5 20H4.5A1.5 1.5 0 0 1 3 18.5V6.5Z")
        s("M12 11V16")
        s("M9.5 13.5H14.5")
    } }

    val Trash2: ImageVector by lazy { icon("svg-trash") {
        s("M4 6.5H20")
        s("M9 6.5V4.5A1 1 0 0 1 10 3.5H14A1 1 0 0 1 15 4.5V6.5")
        s("M6.5 6.5L7.5 19A1.5 1.5 0 0 0 9 20.5H15A1.5 1.5 0 0 0 16.5 19L17.5 6.5")
        s("M10.2 10.5V16.5")
        s("M13.8 10.5V16.5")
    } }

    val Pencil: ImageVector by lazy { icon("svg-pencil") {
        s("M16.5 4.5L19.5 7.5L8.5 18.5L4.5 19.5L5.5 15.5Z")
        s("M14 7L17 10")
    } }

    val Eye: ImageVector by lazy { icon("svg-eye") {
        fill("M9.5 12A2.5 2.5 0 1 0 14.5 12A2.5 2.5 0 1 0 9.5 12Z", 0.2f)
        s("M2.5 12C4.8 7.8 8.2 6 12 6C15.8 6 19.2 7.8 21.5 12C19.2 16.2 15.8 18 12 18C8.2 18 4.8 16.2 2.5 12Z")
        s("M9.5 12A2.5 2.5 0 1 0 14.5 12A2.5 2.5 0 1 0 9.5 12Z")
    } }

    val Download: ImageVector by lazy { icon("svg-download") {
        s("M12 4V14.5")
        s("M7.5 10.5L12 15L16.5 10.5")
        s("M4.5 16.5V18.5A1.5 1.5 0 0 0 6 20H18A1.5 1.5 0 0 0 19.5 18.5V16.5")
    } }

    val Upload: ImageVector by lazy { icon("svg-upload") {
        s("M12 15V4.5")
        s("M7.5 8.5L12 4L16.5 8.5")
        s("M4.5 16.5V18.5A1.5 1.5 0 0 0 6 20H18A1.5 1.5 0 0 0 19.5 18.5V16.5")
    } }

    val ExternalLink: ImageVector by lazy { icon("svg-ext-link") {
        s("M15 4H20V9")
        s("M11 13L20 4")
        s("M18 13.5V18.5A1.5 1.5 0 0 1 16.5 20H5.5A1.5 1.5 0 0 1 4 18.5V7.5A1.5 1.5 0 0 1 5.5 6H10.5")
    } }

    // Sculpted globe for Overseas Proxy / Network Bridge
    val Globe: ImageVector by lazy { icon("svg-globe") {
        fill("M3 12A9 9 0 1 0 21 12A9 9 0 1 0 3 12Z", 0.14f)
        s("M3 12A9 9 0 1 0 21 12A9 9 0 1 0 3 12Z")
        s("M12 3C9.5 6.2 8.5 9 8.5 12C8.5 15 9.5 17.8 12 21")
        s("M12 3C14.5 6.2 15.5 9 15.5 12C15.5 15 14.5 17.8 12 21")
        s("M3.6 9.5H20.4")
        s("M3.6 14.5H20.4")
    } }

    val Search: ImageVector by lazy { icon("svg-search") {
        fill("M4.5 10.5A6 6 0 1 0 16.5 10.5A6 6 0 1 0 4.5 10.5Z", 0.12f)
        s("M4.5 10.5A6 6 0 1 0 16.5 10.5A6 6 0 1 0 4.5 10.5Z")
        s("M15 15L19.8 19.8")
    } }

    val Music: ImageVector by lazy { icon("svg-music") {
        s("M9 17.5V6L19 4V15.5")
        s("M4.5 17.5A2.25 2.25 0 1 0 9 17.5A2.25 2.25 0 1 0 4.5 17.5Z")
        s("M14.5 15.5A2.25 2.25 0 1 0 19 15.5A2.25 2.25 0 1 0 14.5 15.5Z")
    } }

    val Image: ImageVector by lazy { icon("svg-image") {
        fill("M4 6A2 2 0 0 1 6 4H18A2 2 0 0 1 20 6V18A2 2 0 0 1 18 20H6A2 2 0 0 1 4 18V6Z", 0.12f)
        s("M4 6A2 2 0 0 1 6 4H18A2 2 0 0 1 20 6V18A2 2 0 0 1 18 20H6A2 2 0 0 1 4 18V6Z")
        s("M7.5 9A1.5 1.5 0 1 0 10.5 9A1.5 1.5 0 1 0 7.5 9Z")
        s("M20 15L15.5 10.8L6.5 19.8")
    } }

    // Sculpted Play-Frame Video SVG
    val Film: ImageVector by lazy { icon("svg-video-frame") {
        fill("M3.5 6.5A2.5 2.5 0 0 1 6 4H18A2.5 2.5 0 0 1 20.5 6.5V17.5A2.5 2.5 0 0 1 18 20H6A2.5 2.5 0 0 1 3.5 17.5V6.5Z", 0.16f)
        s("M3.5 6.5A2.5 2.5 0 0 1 6 4H18A2.5 2.5 0 0 1 20.5 6.5V17.5A2.5 2.5 0 0 1 18 20H6A2.5 2.5 0 0 1 3.5 17.5V6.5Z")
        fill("M10 9L15.5 12L10 15Z", 0.75f)
        s("M10 9L15.5 12L10 15V9Z")
    } }

    val Link: ImageVector by lazy { icon("svg-link") {
        s("M9.5 13.5A4.5 4.5 0 0 0 16 14.5L18.5 12A4.5 4.5 0 0 0 12 5.5L10.5 7")
        s("M14.5 10.5A4.5 4.5 0 0 0 8 9.5L5.5 12A4.5 4.5 0 0 0 12 18.5L13.5 17")
    } }

    val Scissors: ImageVector by lazy { icon("svg-scissors") {
        s("M4 6.5A2.5 2.5 0 1 0 9 6.5A2.5 2.5 0 1 0 4 6.5Z")
        s("M4 17.5A2.5 2.5 0 1 0 9 17.5A2.5 2.5 0 1 0 4 17.5Z")
        s("M8.5 8L19.5 19")
        s("M19.5 5L8.5 16")
    } }

    val UserPlus: ImageVector by lazy { icon("svg-user-plus") {
        fill("M6 7.5A3.5 3.5 0 1 0 13 7.5A3.5 3.5 0 1 0 6 7.5Z", 0.16f)
        s("M6 7.5A3.5 3.5 0 1 0 13 7.5A3.5 3.5 0 1 0 6 7.5Z")
        s("M3.5 20V18A4 4 0 0 1 7.5 14H11.5A4 4 0 0 1 15.5 18V20")
        s("M19 8V14")
        s("M16 11H22")
    } }

    val LogIn: ImageVector by lazy { icon("svg-login") {
        s("M14.5 4H18.5A1.5 1.5 0 0 1 20 5.5V18.5A1.5 1.5 0 0 1 18.5 20H14.5")
        s("M10 16.5L14.5 12L10 7.5")
        s("M14.5 12H3.5")
    } }

    val Wallet: ImageVector by lazy { icon("svg-wallet") {
        fill("M3.5 7A2 2 0 0 1 5.5 5H18.5A2 2 0 0 1 20.5 7V17A2 2 0 0 1 18.5 19H5.5A2 2 0 0 1 3.5 17V7Z", 0.15f)
        s("M3.5 7A2 2 0 0 1 5.5 5H18.5A2 2 0 0 1 20.5 7V17A2 2 0 0 1 18.5 19H5.5A2 2 0 0 1 3.5 17V7Z")
        s("M15.5 10.5H20.5V13.5H15.5A1.5 1.5 0 0 1 15.5 10.5Z")
    } }

    val Coins: ImageVector by lazy { icon("svg-coins") {
        fill("M4.5 9A5.5 5.5 0 1 0 15.5 9A5.5 5.5 0 1 0 4.5 9Z", 0.15f)
        s("M4.5 9A5.5 5.5 0 1 0 15.5 9A5.5 5.5 0 1 0 4.5 9Z")
        s("M16.5 10.8A5.5 5.5 0 1 1 10.8 18")
    } }

    val Package: ImageVector by lazy { icon("svg-package") {
        fill("M12 3L20 7.5V16.5L12 21L4 16.5V7.5Z", 0.14f)
        s("M12 3L20 7.5V16.5L12 21L4 16.5V7.5Z")
        s("M4 7.5L12 12L20 7.5")
        s("M12 12V21")
    } }

    val Brain: ImageVector by lazy { icon("svg-ai-chip") {
        fill("M6 6.5A2.5 2.5 0 0 1 8.5 4H15.5A2.5 2.5 0 0 1 18 6.5V17.5A2.5 2.5 0 0 1 15.5 20H8.5A2.5 2.5 0 0 1 6 17.5V6.5Z", 0.15f)
        s("M12 3V5.5")
        s("M12 18.5V21")
        s("M3.5 10H6")
        s("M3.5 14H6")
        s("M18 10H20.5")
        s("M18 14H20.5")
        s("M6 7.5A2 2 0 0 1 8 5.5H16A2 2 0 0 1 18 7.5V16.5A2 2 0 0 1 16 18.5H8A2 2 0 0 1 6 16.5V7.5Z")
        s("M12 8.5L13.2 11.2L15.8 12L13.2 12.8L12 15.5L10.8 12.8L8.2 12L10.8 11.2Z")
    } }

    val Library: ImageVector by lazy { icon("svg-library") {
        s("M4.5 4.5V19.5")
        s("M9 6V19.5")
        s("M13.5 5.5V19.5")
        s("M17 6.5L20 19.5")
    } }

    val Lightbulb: ImageVector by lazy { icon("svg-lightbulb") {
        fill("M7 9.5A5 5 0 1 1 17 9.5C17 11.8 15.3 13 14.8 14.8H9.2C8.7 13 7 11.8 7 9.5Z", 0.16f)
        s("M7 9.5A5 5 0 1 1 17 9.5C17 11.8 15.3 13 14.8 14.8H9.2C8.7 13 7 11.8 7 9.5Z")
        s("M9.5 18H14.5")
        s("M10.5 21H13.5")
    } }

    val Workflow: ImageVector by lazy { icon("svg-workflow") {
        fill("M4 4.5H9.5V10H4Z", 0.16f)
        fill("M14.5 14H20V19.5H14.5Z", 0.16f)
        s("M4 5.5A1.5 1.5 0 0 1 5.5 4H8.5A1.5 1.5 0 0 1 10 5.5V8.5A1.5 1.5 0 0 1 8.5 10H5.5A1.5 1.5 0 0 1 4 8.5V5.5Z")
        s("M14 15.5A1.5 1.5 0 0 1 15.5 14H18.5A1.5 1.5 0 0 1 20 15.5V18.5A1.5 1.5 0 0 1 18.5 20H15.5A1.5 1.5 0 0 1 14 18.5V15.5Z")
        s("M7 10V15A2 2 0 0 0 9 17H14")
    } }

    val Database: ImageVector by lazy { icon("svg-database") {
        fill("M4.5 6C4.5 4.3 7.8 3.5 12 3.5C16.2 3.5 19.5 4.3 19.5 6V18C19.5 19.7 16.2 20.5 12 20.5C7.8 20.5 4.5 19.7 4.5 18V6Z", 0.14f)
        s("M4.5 6C4.5 7.5 7.8 8.5 12 8.5C16.2 8.5 19.5 7.5 19.5 6C19.5 4.5 16.2 3.5 12 3.5C7.8 3.5 4.5 4.5 4.5 6Z")
        s("M4.5 12C4.5 13.5 7.8 14.5 12 14.5C16.2 14.5 19.5 13.5 19.5 12")
        s("M4.5 6V18C4.5 19.5 7.8 20.5 12 20.5C16.2 20.5 19.5 19.5 19.5 18V6")
    } }

    val ShieldCheck: ImageVector by lazy { icon("svg-shield-check") {
        fill("M12 3L19.5 6V12C19.5 16.5 16.2 19.8 12 21C7.8 19.8 4.5 16.5 4.5 12V6L12 3Z", 0.16f)
        s("M12 3L19.5 6V12C19.5 16.5 16.2 19.8 12 21C7.8 19.8 4.5 16.5 4.5 12V6L12 3Z")
        s("M9.2 12L11.2 14L15 9.8")
    } }

    val ShieldAlert: ImageVector by lazy { icon("svg-shield-alert") {
        fill("M12 3L19.5 6V12C19.5 16.5 16.2 19.8 12 21C7.8 19.8 4.5 16.5 4.5 12V6L12 3Z", 0.16f)
        s("M12 3L19.5 6V12C19.5 16.5 16.2 19.8 12 21C7.8 19.8 4.5 16.5 4.5 12V6L12 3Z")
        s("M12 8.5V12.5")
        s("M12 16H12.01")
    } }

    val TriangleAlert: ImageVector by lazy { icon("svg-tri-alert") {
        fill("M12 3.5L21 19.5H3Z", 0.16f)
        s("M12 3.5L21 19.5H3L12 3.5Z")
        s("M12 9.5V13.5")
        s("M12 16.5H12.01")
    } }

    val CircleAlert: ImageVector by lazy { icon("svg-circle-alert") {
        fill("M3 12A9 9 0 1 0 21 12A9 9 0 1 0 3 12Z", 0.14f)
        s("M3 12A9 9 0 1 0 21 12A9 9 0 1 0 3 12Z")
        s("M12 8V12.2")
        s("M12 16H12.01")
    } }

    val CircleCheck: ImageVector by lazy { icon("svg-circle-check") {
        fill("M3 12A9 9 0 1 0 21 12A9 9 0 1 0 3 12Z", 0.15f)
        s("M3 12A9 9 0 1 0 21 12A9 9 0 1 0 3 12Z")
        s("M8.8 12.2L11 14.5L15.6 9.6")
    } }

    val CircleCheckBig: ImageVector by lazy { icon("svg-check-big") {
        s("M20.8 10.2A9 9 0 1 1 16.5 4.2")
        s("M9 11.5L12 14.5L20.5 5")
    } }

    val Monitor: ImageVector by lazy { icon("svg-monitor") {
        fill("M3.5 5A1.5 1.5 0 0 1 5 3.5H19A1.5 1.5 0 0 1 20.5 5V14A1.5 1.5 0 0 1 19 15.5H5A1.5 1.5 0 0 1 3.5 14V5Z", 0.14f)
        s("M3.5 5A1.5 1.5 0 0 1 5 3.5H19A1.5 1.5 0 0 1 20.5 5V14A1.5 1.5 0 0 1 19 15.5H5A1.5 1.5 0 0 1 3.5 14V5Z")
        s("M12 15.5V20")
        s("M8 20H16")
    } }

    val Smartphone: ImageVector by lazy { icon("svg-phone") {
        fill("M6.5 4A2 2 0 0 1 8.5 2H15.5A2 2 0 0 1 17.5 4V20A2 2 0 0 1 15.5 22H8.5A2 2 0 0 1 6.5 20V4Z", 0.14f)
        s("M6.5 4A2 2 0 0 1 8.5 2H15.5A2 2 0 0 1 17.5 4V20A2 2 0 0 1 15.5 22H8.5A2 2 0 0 1 6.5 20V4Z")
        s("M12 18.2H12.01")
    } }

    val MousePointerClick: ImageVector by lazy { icon("svg-touch-ctrl") {
        s("M9 3.5L11.5 18L14.3 13.5L19.5 12L9 3.5Z")
        s("M14.5 14.5L18.5 18.5")
    } }

    val Maximize2: ImageVector by lazy { icon("svg-max2") {
        s("M15 3.5H20.5V9")
        s("M9 20.5H3.5V15")
        s("M20.5 3.5L14 10")
        s("M3.5 20.5L10 14")
    } }

    val Sun: ImageVector by lazy { icon("svg-sun") {
        fill("M8.5 12A3.5 3.5 0 1 0 15.5 12A3.5 3.5 0 1 0 8.5 12Z", 0.2f)
        s("M8.5 12A3.5 3.5 0 1 0 15.5 12A3.5 3.5 0 1 0 8.5 12Z")
        s("M12 2.5V5")
        s("M12 19V21.5")
        s("M2.5 12H5")
        s("M19 12H21.5")
        s("M5.3 5.3L7 7")
        s("M17 17L18.7 18.7")
        s("M5.3 18.7L7 17")
        s("M17 7L18.7 5.3")
    } }

    val Moon: ImageVector by lazy { icon("svg-moon") {
        fill("M12 3.5A7.5 7.5 0 0 0 20.5 14A8.5 8.5 0 1 1 10 3.5C10.7 3.4 11.4 3.4 12 3.5Z", 0.16f)
        s("M12 3.5A7.5 7.5 0 0 0 20.5 14A8.5 8.5 0 1 1 10 3.5C10.7 3.4 11.4 3.4 12 3.5Z")
    } }

    val PanelLeft: ImageVector by lazy { icon("svg-panel-left") {
        s("M4 5.5A1.5 1.5 0 0 1 5.5 4H18.5A1.5 1.5 0 0 1 20 5.5V18.5A1.5 1.5 0 0 1 18.5 20H5.5A1.5 1.5 0 0 1 4 18.5V5.5Z")
        s("M9 4V20")
    } }

    val Pin: ImageVector by lazy { icon("svg-pin") {
        s("M12 16.5V21.5")
        s("M8.5 4.5H15.5L14.5 11L17.5 14V16.5H6.5V14L9.5 11Z")
    } }

    val CircleArrowUp: ImageVector by lazy { icon("svg-circle-up") {
        s("M3 12A9 9 0 1 0 21 12A9 9 0 1 0 3 12Z")
        s("M12 16V8")
        s("M8.5 11.5L12 8L15.5 11.5")
    } }

    val Eraser: ImageVector by lazy { icon("svg-eraser") {
        s("M7 20L3.5 16.5A2 2 0 0 1 3.5 13.7L12.7 4.5A2 2 0 0 1 15.5 4.5L19.8 8.8A2 2 0 0 1 19.8 11.6L11.4 20Z")
        s("M11 20H21")
        s("M7.5 10.5L13.8 16.8")
    } }

    val Mic: ImageVector by lazy { icon("svg-mic") {
        fill("M9 5A3 3 0 0 1 15 5V11A3 3 0 0 1 9 11V5Z", 0.16f)
        s("M9 5A3 3 0 0 1 15 5V11A3 3 0 0 1 9 11V5Z")
        s("M5.5 11A6.5 6.5 0 0 0 18.5 11")
        s("M12 17.5V21")
        s("M8.5 21H15.5")
    } }

    val Keyboard: ImageVector by lazy { icon("svg-keyboard") {
        fill("M3 7A2 2 0 0 1 5 5H19A2 2 0 0 1 21 7V17A2 2 0 0 1 19 19H5A2 2 0 0 1 3 17V7Z", 0.13f)
        s("M3 7A2 2 0 0 1 5 5H19A2 2 0 0 1 21 7V17A2 2 0 0 1 19 19H5A2 2 0 0 1 3 17V7Z")
        s("M7 9.5H7.01")
        s("M10.3 9.5H10.31")
        s("M13.7 9.5H13.71")
        s("M17 9.5H17.01")
        s("M7 12.8H7.01")
        s("M10.3 12.8H10.31")
        s("M13.7 12.8H13.71")
        s("M17 12.8H17.01")
        s("M8 15.8H16")
    } }

    val AudioLines: ImageVector by lazy { icon("svg-audio-lines") {
        s("M3 10.5V13.5")
        s("M7.5 7V17")
        s("M12 4V20")
        s("M16.5 7.5V16.5")
        s("M21 10.5V13.5")
    } }

    val Volume2: ImageVector by lazy { icon("svg-volume-2") {
        fill("M11 5L6 9H3V15H6L11 19V5Z", 0.14f)
        s("M11 5L6 9H3V15H6L11 19V5Z")
        s("M15.5 8.8A4.8 4.8 0 0 1 15.5 15.2")
        s("M18.6 6.2A8.5 8.5 0 0 1 18.6 17.8")
    } }

    val RotateCcw: ImageVector by lazy { icon("svg-rotate-ccw") {
        s("M3.5 12A8.5 8.5 0 1 0 6.2 5.8L3.5 8.5")
        s("M3.5 4V8.5H8")
    } }

    // ── Overseas & Domestic Social Platform Brand SVGs ─────────────────────────
    val PlatformYouTube: ImageVector by lazy { icon("svg-plat-youtube") {
        fill("M3 7.5C3 5.6 4.6 4 6.5 4H17.5C19.4 4 21 5.6 21 7.5V16.5C21 18.4 19.4 20 17.5 20H6.5C4.6 20 3 18.4 3 16.5V7.5Z", 0.16f)
        s("M3 7.5C3 5.6 4.6 4 6.5 4H17.5C19.4 4 21 5.6 21 7.5V16.5C21 18.4 19.4 20 17.5 20H6.5C4.6 20 3 18.4 3 16.5V7.5Z")
        fill("M10 9L15.5 12L10 15Z", 0.9f)
    } }

    val PlatformTikTok: ImageVector by lazy { icon("svg-plat-tiktok") {
        s("M13.5 4V15.5A3.5 3.5 0 1 1 10 12")
        s("M13.5 4C14.2 7 16.5 8.8 19.5 9")
    } }

    val PlatformInstagram: ImageVector by lazy { icon("svg-plat-instagram") {
        fill("M4 7A3 3 0 0 1 7 4H17A3 3 0 0 1 20 7V17A3 3 0 0 1 17 20H7A3 3 0 0 1 4 17V7Z", 0.14f)
        s("M4 7A3 3 0 0 1 7 4H17A3 3 0 0 1 20 7V17A3 3 0 0 1 17 20H7A3 3 0 0 1 4 17V7Z")
        s("M8.2 12A3.8 3.8 0 1 0 15.8 12A3.8 3.8 0 1 0 8.2 12Z")
        fill("M16.4 7.5A0.9 0.9 0 1 0 18.2 7.5A0.9 0.9 0 1 0 16.4 7.5Z", 0.9f)
    } }

    val PlatformBilibili: ImageVector by lazy { icon("svg-plat-bilibili") {
        fill("M4 8.5A2.5 2.5 0 0 1 6.5 6H17.5A2.5 2.5 0 0 1 20 8.5V17A2.5 2.5 0 0 1 17.5 19.5H6.5A2.5 2.5 0 0 1 4 17V8.5Z", 0.14f)
        s("M8 3.5L10.5 6")
        s("M16 3.5L13.5 6")
        s("M4 8.5A2.5 2.5 0 0 1 6.5 6H17.5A2.5 2.5 0 0 1 20 8.5V17A2.5 2.5 0 0 1 17.5 19.5H6.5A2.5 2.5 0 0 1 4 17V8.5Z")
        s("M8.5 11.5V13.5")
        s("M15.5 11.5V13.5")
    } }

    val PlatformX: ImageVector by lazy { icon("svg-plat-x") {
        s("M4.5 4.5L19.5 19.5")
        s("M19.5 4.5L4.5 19.5")
    } }

    fun forVideoPlatform(platform: String): ImageVector = when (platform.lowercase()) {
        "youtube" -> PlatformYouTube
        "tiktok", "douyin" -> PlatformTikTok
        "instagram" -> PlatformInstagram
        "bilibili" -> PlatformBilibili
        "x/twitter", "x" -> PlatformX
        else -> Film
    }

    val Camera: ImageVector by lazy { icon("svg-camera") {
        s("M4 8.5A2 2 0 0 1 6 6.5H8L9.5 4.5H14.5L16 6.5H18A2 2 0 0 1 20 8.5V18A2 2 0 0 1 18 20H6A2 2 0 0 1 4 18V8.5Z")
        s("M12 10A3.2 3.2 0 1 0 12 16.4A3.2 3.2 0 1 0 12 10Z")
    } }

    val Paperclip: ImageVector by lazy { icon("svg-paperclip") {
        s("M21.44 11.05L12.25 20.24A6 6 0 0 1 3.76 11.75L12.33 3.18A4 4 0 0 1 17.99 8.84L9.41 17.41A2 2 0 0 1 6.58 14.58L14.5 6.66")
    } }

    val Scale: ImageVector by lazy { icon("svg-scale") {
        s("M12 3V20")
        s("M5 7H19")
        s("M5 7L2.5 13H7.5L5 7Z")
        s("M19 7L16.5 13H21.5L19 7Z")
        s("M8.5 20H15.5")
    } }

    val Sliders: ImageVector by lazy { icon("svg-sliders") {
        s("M4 7H20")
        s("M4 12H20")
        s("M4 17H20")
        s("M9 5A2 2 0 1 0 9 9A2 2 0 1 0 9 5Z")
        s("M15 10A2 2 0 1 0 15 14A2 2 0 1 0 15 10Z")
        s("M10 15A2 2 0 1 0 10 19A2 2 0 1 0 10 15Z")
    } }

    val Smile: ImageVector by lazy { icon("svg-smile") {
        fill("M4 12A8 8 0 1 0 20 12A8 8 0 1 0 4 12Z", 0.10f)
        s("M4 12A8 8 0 1 0 20 12A8 8 0 1 0 4 12Z")
        s("M8.5 14.2C9.4 15.6 10.6 16.3 12 16.3C13.4 16.3 14.6 15.6 15.5 14.2")
        s("M9.2 10H9.3")
        s("M14.7 10H14.8")
    } }

    val Heart: ImageVector by lazy { icon("svg-heart") {
        fill("M12 20S4.5 15.1 4.5 9.6A4.2 4.2 0 0 1 12 7A4.2 4.2 0 0 1 19.5 9.6C19.5 15.1 12 20 12 20Z", 0.14f)
        s("M12 20S4.5 15.1 4.5 9.6A4.2 4.2 0 0 1 12 7A4.2 4.2 0 0 1 19.5 9.6C19.5 15.1 12 20 12 20Z")
    } }

    val Compass: ImageVector by lazy { icon("svg-compass") {
        fill("M4 12A8 8 0 1 0 20 12A8 8 0 1 0 4 12Z", 0.10f)
        s("M4 12A8 8 0 1 0 20 12A8 8 0 1 0 4 12Z")
        s("M14.8 9.2L13.1 13.1L9.2 14.8L10.9 10.9L14.8 9.2Z")
    } }

    val Layers: ImageVector by lazy { icon("svg-layers") {
        fill("M12 4L3.5 8.5L12 13L20.5 8.5L12 4Z", 0.14f)
        s("M12 4L3.5 8.5L12 13L20.5 8.5L12 4Z")
        s("M3.5 12.2L12 16.7L20.5 12.2")
        s("M3.5 15.9L12 20.4L20.5 15.9")
    } }

    val Clock: ImageVector by lazy { icon("svg-clock") {
        fill("M4 12A8 8 0 1 0 20 12A8 8 0 1 0 4 12Z", 0.10f)
        s("M4 12A8 8 0 1 0 20 12A8 8 0 1 0 4 12Z")
        s("M12 7.5V12L15 13.8")
    } }

    val User: ImageVector by lazy { icon("svg-user") {
        fill("M12 4.5A3.6 3.6 0 1 0 12 11.7A3.6 3.6 0 1 0 12 4.5Z", 0.13f)
        s("M12 4.5A3.6 3.6 0 1 0 12 11.7A3.6 3.6 0 1 0 12 4.5Z")
        s("M5 19.5C5.6 16.2 8.4 14.3 12 14.3C15.6 14.3 18.4 16.2 19 19.5")
    } }

    val Info: ImageVector by lazy { icon("svg-info") {
        fill("M4 12A8 8 0 1 0 20 12A8 8 0 1 0 4 12Z", 0.10f)
        s("M4 12A8 8 0 1 0 20 12A8 8 0 1 0 4 12Z")
        s("M12 11V16")
        s("M12 8H12.01")
    } }

    val BulletList: ImageVector by lazy { icon("svg-bullet-list") {
        s("M8.5 7H19.5")
        s("M8.5 12H19.5")
        s("M8.5 17H19.5")
        s("M4.8 7H4.81", 2.6f)
        s("M4.8 12H4.81", 2.6f)
        s("M4.8 17H4.81", 2.6f)
    } }

    val Fingerprint: ImageVector by lazy { icon("svg-fingerprint") {
        s("M12 11V13.8C12 15.8 11.4 17.7 10.3 19.3")
        s("M8.4 12.2C8.4 10.2 10 8.6 12 8.6C14 8.6 15.6 10.2 15.6 12.2C15.6 14.8 15 17.1 13.8 19.1")
        s("M6 12.2C6 8.9 8.7 6.2 12 6.2C15.3 6.2 18 8.9 18 12.2C18 14.5 17.6 16.5 16.9 18.2")
        s("M5.6 17.4C5.1 15.9 4.8 14.1 4.8 12.2")
        s("M7.4 18.6C8.1 17 8.4 15.1 8.4 13.4")
        s("M7.3 4.9C8.7 4 10.3 3.6 12 3.6C15.7 3.6 18.8 5.9 20 9.1")
    } }

    val CalendarClock: ImageVector by lazy { icon("svg-calendar-clock") {
        fill("M4 7.5A2 2 0 0 1 6 5.5H18A2 2 0 0 1 20 7.5V10H4Z", 0.12f)
        s("M19 10V7.5A2 2 0 0 0 17 5.5H6A2 2 0 0 0 4 7.5V17.5A2 2 0 0 0 6 19.5H10.5")
        s("M8 3.5V6.5")
        s("M15 3.5V6.5")
        s("M4 9.5H19")
        fill("M12.5 16.5A4 4 0 1 0 20.5 16.5A4 4 0 1 0 12.5 16.5Z", 0.12f)
        s("M12.5 16.5A4 4 0 1 0 20.5 16.5A4 4 0 1 0 12.5 16.5Z", 1.75f)
        s("M16.5 14.8V16.6L17.8 17.5", 1.65f)
    } }

    val MemoryCloud: ImageVector by lazy { icon("svg-memory-cloud") {
        fill("M7.5 17.5H16.8A3.7 3.7 0 0 0 17.1 10.1A5.2 5.2 0 0 0 7.1 9.1A4.2 4.2 0 0 0 7.5 17.5Z", 0.14f)
        s("M7.5 17.5H16.8A3.7 3.7 0 0 0 17.1 10.1A5.2 5.2 0 0 0 7.1 9.1A4.2 4.2 0 0 0 7.5 17.5Z")
        s("M9 19.8H9.01", 2.2f)
        s("M6.6 21.1H6.61", 1.8f)
    } }

    val GridNodes: ImageVector by lazy { icon("svg-grid-nodes") {
        fill("M6.5 5.5A2.5 2.5 0 1 0 6.5 10.5A2.5 2.5 0 1 0 6.5 5.5Z", 0.14f)
        s("M6.5 5.5A2.5 2.5 0 1 0 6.5 10.5A2.5 2.5 0 1 0 6.5 5.5Z", 1.7f)
        s("M17.5 5.5A2.5 2.5 0 1 0 17.5 10.5A2.5 2.5 0 1 0 17.5 5.5Z", 1.7f)
        s("M6.5 13.5A2.5 2.5 0 1 0 6.5 18.5A2.5 2.5 0 1 0 6.5 13.5Z", 1.7f)
        s("M17.5 13.5A2.5 2.5 0 1 0 17.5 18.5A2.5 2.5 0 1 0 17.5 13.5Z", 1.7f)
        s("M9.5 10.5L14.5 13.5", 1.4f)
        s("M14.5 10.5L9.5 13.5", 1.4f)
    } }

    // ── Access Tiers, Approvals, Side-Chats, Portability & Companion SVGs ────
    // Shield with eye inside (Read-Only tier)
    val TierReadOnly: ImageVector by lazy { icon("svg-tier-readonly") {
        fill("M12 2.8L19.2 5.7V11.6C19.2 16.2 16.1 19.6 12 21.1C7.9 19.6 4.8 16.2 4.8 11.6V5.7L12 2.8Z", 0.12f)
        s("M12 2.8L19.2 5.7V11.6C19.2 16.2 16.1 19.6 12 21.1C7.9 19.6 4.8 16.2 4.8 11.6V5.7L12 2.8Z")
        s("M7.5 11.8C8.9 9.7 10.4 8.9 12 8.9C13.6 8.9 15.1 9.7 16.5 11.8C15.1 13.9 13.6 14.7 12 14.7C10.4 14.7 8.9 13.9 7.5 11.8Z", 1.7f)
        fill("M10.7 11.8A1.3 1.3 0 1 0 13.3 11.8A1.3 1.3 0 1 0 10.7 11.8Z", 0.85f)
    } }

    // Shield with diagonal pencil inside (Workspace tier)
    val TierWorkspace: ImageVector by lazy { icon("svg-tier-workspace") {
        fill("M12 2.8L19.2 5.7V11.6C19.2 16.2 16.1 19.6 12 21.1C7.9 19.6 4.8 16.2 4.8 11.6V5.7L12 2.8Z", 0.14f)
        s("M12 2.8L19.2 5.7V11.6C19.2 16.2 16.1 19.6 12 21.1C7.9 19.6 4.8 16.2 4.8 11.6V5.7L12 2.8Z")
        s("M13.6 8.5L15.7 10.6L10.6 15.7L8.2 16.2L8.7 13.8Z", 1.65f)
        s("M12.5 9.6L14.6 11.7", 1.55f)
    } }

    // Shield with lightning bolt inside (Full Access tier)
    val TierFullAccess: ImageVector by lazy { icon("svg-tier-full-access") {
        fill("M12 2.8L19.2 5.7V11.6C19.2 16.2 16.1 19.6 12 21.1C7.9 19.6 4.8 16.2 4.8 11.6V5.7L12 2.8Z", 0.16f)
        s("M12 2.8L19.2 5.7V11.6C19.2 16.2 16.1 19.6 12 21.1C7.9 19.6 4.8 16.2 4.8 11.6V5.7L12 2.8Z")
        fill("M12.9 7.2L8.8 12.6H12L11.1 16.8L15.2 11.4H12L12.9 7.2Z", 0.28f)
        s("M12.9 7.2L8.8 12.6H12L11.1 16.8L15.2 11.4H12L12.9 7.2Z", 1.6f)
    } }

    // Rounded scalloped seal badge with check (Approval Granted)
    val ApprovalGrant: ImageVector by lazy { icon("svg-approval-grant") {
        fill("M12 3L14.4 4.7L17.3 4.8L18.4 7.5L20.7 9.3L20.1 12.1L20.7 15L18.4 16.8L17.3 19.5L14.4 19.6L12 21.3L9.6 19.6L6.7 19.5L5.6 16.8L3.3 15L3.9 12.1L3.3 9.3L5.6 7.5L6.7 4.8L9.6 4.7Z", 0.15f)
        s("M12 3L14.4 4.7L17.3 4.8L18.4 7.5L20.7 9.3L20.1 12.1L20.7 15L18.4 16.8L17.3 19.5L14.4 19.6L12 21.3L9.6 19.6L6.7 19.5L5.6 16.8L3.3 15L3.9 12.1L3.3 9.3L5.6 7.5L6.7 4.8L9.6 4.7Z")
        s("M8.7 12.2L11 14.5L15.4 9.7")
    } }

    // Circle with diagonal slash (Approval Denied)
    val ApprovalDenied: ImageVector by lazy { icon("svg-approval-denied") {
        fill("M3.5 12A8.5 8.5 0 1 0 20.5 12A8.5 8.5 0 1 0 3.5 12Z", 0.12f)
        s("M3.5 12A8.5 8.5 0 1 0 20.5 12A8.5 8.5 0 1 0 3.5 12Z")
        s("M6.1 6.1L17.9 17.9")
    } }

    // Globe with tiny padlock corner (Domain Approval)
    val ApprovalDomain: ImageVector by lazy { icon("svg-approval-domain") {
        fill("M19.8 11.5A8.2 8.2 0 1 0 11.6 20", 0.10f)
        s("M19.8 11.5A8.2 8.2 0 1 0 11.6 20")
        s("M11.6 3.5C9.3 6.2 8.4 8.9 8.4 11.7C8.4 14.5 9.3 17.2 11.6 20", 1.75f)
        s("M11.6 3.5C13.6 5.8 14.5 8.2 14.7 10.6", 1.75f)
        s("M3.9 9.2H19.4", 1.7f)
        s("M3.9 14.2H12.5", 1.7f)
        fill("M14.5 15.2A1 1 0 0 1 15.5 14.2H19.7A1 1 0 0 1 20.7 15.2V19.6A1 1 0 0 1 19.7 20.6H15.5A1 1 0 0 1 14.5 19.6Z", 0.2f)
        s("M14.5 15.2A1 1 0 0 1 15.5 14.2H19.7A1 1 0 0 1 20.7 15.2V19.6A1 1 0 0 1 19.7 20.6H15.5A1 1 0 0 1 14.5 19.6Z", 1.7f)
        s("M16 14.2V12.8A1.6 1.6 0 0 1 19.2 12.8V14.2", 1.65f)
    } }

    // Signal beacon with symmetric broadcast waves (Network Approval)
    val ApprovalNetwork: ImageVector by lazy { icon("svg-approval-network") {
        fill("M10.4 13.4A1.6 1.6 0 1 0 13.6 13.4A1.6 1.6 0 1 0 10.4 13.4Z", 0.9f)
        s("M12 15V20")
        s("M8.5 16.9A5 5 0 0 1 8.5 9.9")
        s("M15.5 9.9A5 5 0 0 1 15.5 16.9")
        s("M5.6 19.4A8.8 8.8 0 0 1 5.6 7.4")
        s("M18.4 7.4A8.8 8.8 0 0 1 18.4 19.4")
    } }

    // Overlapping dual chat bubbles (Standalone Side-Chats)
    val SideChat: ImageVector by lazy { icon("svg-side-chat") {
        s("M9.5 6.8C9.5 5.2 10.8 4 12.4 4H18.2C19.8 4 21 5.2 21 6.8V11.2C21 12.8 19.8 14 18.2 14H17.2V16.4L14.4 14", 1.8f)
        fill("M3 10.5C3 8.8 4.3 7.5 6 7.5H12.2C13.9 7.5 15.2 8.8 15.2 10.5V14.8C15.2 16.5 13.9 17.8 12.2 17.8H7.2L3.8 20.5V17.4C3.3 16.7 3 15.8 3 14.8Z", 0.16f)
        s("M3 10.5C3 8.8 4.3 7.5 6 7.5H12.2C13.9 7.5 15.2 8.8 15.2 10.5V14.8C15.2 16.5 13.9 17.8 12.2 17.8H7.2L3.8 20.5V17.4C3.3 16.7 3 15.8 3 14.8Z")
        s("M6.8 12.6H11.4", 1.65f)
    } }

    // Deep open tray with downward arrow-in (Import Bundle)
    val ImportBundle: ImageVector by lazy { icon("svg-import-bundle") {
        fill("M3.5 13.2H7.6L9.2 15.8H14.8L16.4 13.2H20.5V18.2A2 2 0 0 1 18.5 20.2H5.5A2 2 0 0 1 3.5 18.2Z", 0.14f)
        s("M3.5 13.2H7.6L9.2 15.8H14.8L16.4 13.2H20.5V18.2A2 2 0 0 1 18.5 20.2H5.5A2 2 0 0 1 3.5 18.2Z")
        s("M3.5 13.2L5.4 7.8A1.6 1.6 0 0 1 6.9 6.7H8.4")
        s("M20.5 13.2L18.6 7.8A1.6 1.6 0 0 0 17.1 6.7H15.6")
        s("M12 3.2V11.8")
        s("M9 8.8L12 11.8L15 8.8")
    } }

    // Deep open tray with upward arrow-out (Export Bundle)
    val ExportBundle: ImageVector by lazy { icon("svg-export-bundle") {
        fill("M3.5 13.2H7.6L9.2 15.8H14.8L16.4 13.2H20.5V18.2A2 2 0 0 1 18.5 20.2H5.5A2 2 0 0 1 3.5 18.2Z", 0.14f)
        s("M3.5 13.2H7.6L9.2 15.8H14.8L16.4 13.2H20.5V18.2A2 2 0 0 1 18.5 20.2H5.5A2 2 0 0 1 3.5 18.2Z")
        s("M3.5 13.2L5.4 7.8A1.6 1.6 0 0 1 6.9 6.7H8.4")
        s("M20.5 13.2L18.6 7.8A1.6 1.6 0 0 0 17.1 6.7H15.6")
        s("M12 12V3.2")
        s("M9 6.2L12 3.2L15 6.2")
    } }

    // Warm 4-point companion star with floating dots (Companion Spark)
    val CompanionSpark: ImageVector by lazy { icon("svg-companion-spark") {
        fill("M10.4 4.4C11.4 8.7 13 10.3 17.3 11.3C13 12.3 11.4 13.9 10.4 18.2C9.4 13.9 7.8 12.3 3.5 11.3C7.8 10.3 9.4 8.7 10.4 4.4Z", 0.2f)
        s("M10.4 4.4C11.4 8.7 13 10.3 17.3 11.3C13 12.3 11.4 13.9 10.4 18.2C9.4 13.9 7.8 12.3 3.5 11.3C7.8 10.3 9.4 8.7 10.4 4.4Z")
        fill("M16.9 5.4A1.5 1.5 0 1 0 19.9 5.4A1.5 1.5 0 1 0 16.9 5.4Z", 0.88f)
        fill("M16.8 17.4A1.0 1.0 0 1 0 18.8 17.4A1.0 1.0 0 1 0 16.8 17.4Z", 0.55f)
    } }

    // Serrated receipt ticket with itemized line ticks (Bill / Payment Alert)
    val BillAlert: ImageVector by lazy { icon("svg-bill-alert") {
        fill("M5.5 4.8A1.8 1.8 0 0 1 7.3 3H16.7A1.8 1.8 0 0 1 18.5 4.8V20.5L16.2 19L14.1 20.5L12 19L9.9 20.5L7.8 19L5.5 20.5Z", 0.14f)
        s("M5.5 4.8A1.8 1.8 0 0 1 7.3 3H16.7A1.8 1.8 0 0 1 18.5 4.8V20.5L16.2 19L14.1 20.5L12 19L9.9 20.5L7.8 19L5.5 20.5Z")
        s("M8.5 7.8H15.5")
        s("M8.5 11.4H12.2")
        s("M14.4 11.4H15.5")
        s("M8.5 15H11.5")
        s("M14.4 15H15.5")
    } }

    // ── Vector Builders ───────────────────────────────────────────────────────
    private fun ImageVector.Builder.s(d: String, width: Float = 1.95f) {
        addPath(
            pathData = addPathNodes(d),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }

    private fun ImageVector.Builder.fill(d: String, alpha: Float) {
        addPath(
            pathData = addPathNodes(d),
            fill = SolidColor(Color.Black),
            fillAlpha = alpha,
        )
    }

    private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name, defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f
        ).apply { block() }.build()
}
