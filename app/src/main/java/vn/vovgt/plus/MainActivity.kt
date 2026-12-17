package vn.vovgt.plus

import android.Manifest
import android.app.DatePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.content.Intent
import android.app.DownloadManager
import android.os.Environment
import android.webkit.WebChromeClient
import android.view.View
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.exoplayer.offline.Download
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.time.LocalDate

private val Cyan = Color(0xFF72E1D1)
private val Deep = Color(0xFF102437)
private val Royal = Color(0xFF167C80)
private val Pale = Color(0xFFE6F6F2)
private val Background = Color(0xFFF4F7F8)
private val TextDark = Color(0xFF172A3A)
private val TextMuted = Color(0xFF72818F)

class MainActivity : ComponentActivity() {
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val playbackController = mutableStateOf<MediaController?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 11)
        setContent { VovPlusApp(playbackController.value) }
    }
    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, AudioService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            try { playbackController.value = future.get() }
            catch (_: Exception) { playbackController.value = null }
        }, ContextCompat.getMainExecutor(this))
    }
    override fun onStop() {
        playbackController.value = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        super.onStop()
    }
}

private enum class Tab(val label: String, val navLabel: String) {
    LIVE("Radio trực tiếp", "Radio"),
    SCHEDULE("Lịch phát", "Lịch"),
    DOWNLOADS("Tải xuống", "Tải"),
    ACCOUNT("Tài khoản", ""),
    STORAGE("Kho tệp", ""),
    MORE("Khám phá", "Thêm")
}

private data class QueuedMedia(val url: String, val title: String)

@Composable
private fun VovPlusApp(player: MediaController?) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("vov_settings", Context.MODE_PRIVATE) }
    var dark by remember { mutableStateOf(prefs.getBoolean("dark", false)) }
    var confirmedSession by remember { mutableStateOf(prefs.getBoolean("session_confirmed", false)) }
    var selectedTab by remember { mutableStateOf(Tab.LIVE) }
    var visitedTabs by remember { mutableStateOf(setOf(Tab.LIVE)) }
    val selectTab: (Tab) -> Unit = { tab ->
        visitedTabs = visitedTabs + tab
        selectedTab = tab
    }
    var pending by remember { mutableStateOf<QueuedMedia?>(null) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val report: (String) -> Unit = { scope.launch { snackbar.showSnackbar(it) } }

    val download: (String, String) -> Unit = { url, title ->
        when {
            !VovData.validHls(url) -> report("Đường dẫn tải không hợp lệ. Chỉ hỗ trợ HTTPS .m3u8")
            VovData.isLive(url) -> report("Kênh trực tiếp chỉ hỗ trợ nghe. Hãy tải chương trình phát lại.")
            !confirmedSession -> {
                pending = QueuedMedia(url, title)
                selectTab(Tab.ACCOUNT)
                report("Hãy đăng nhập VOV Media trước khi tải.")
            }
            else -> try {
                OfflineStore.enqueue(context, url, title)
                selectTab(Tab.DOWNLOADS)
                report("Đã thêm vào danh sách tải. Bạn có thể thoát màn hình ứng dụng.")
            } catch (ex: Exception) {
                report(ex.message ?: "Không thể bắt đầu tải")
            }
        }
    }

    val listen: (String, String) -> Unit = { url, title ->
        val parsedUri = Uri.parse(url)
        val isLocal = parsedUri.scheme == "content" || parsedUri.scheme == "file"
        if (!isLocal && !VovData.validPlayback(url)) {
            report("Link phát không hợp lệ")
        } else if (player == null) {
            report("Đang kết nối bộ phát âm thanh, thử lại sau.")
        } else try {
            val localMime = if (isLocal) context.contentResolver.getType(parsedUri).orEmpty() else ""
            val mediaBuilder = MediaItem.Builder().setUri(parsedUri).setMediaId(url)
            if (isLocal) {
                if (localMime.isNotBlank()) mediaBuilder.setMimeType(localMime)
            } else {
                val remoteMime = when {
                    url.substringBefore('?').endsWith(".m3u8", true) -> MimeTypes.APPLICATION_M3U8
                    url.substringBefore('?').endsWith(".mp4", true) -> MimeTypes.VIDEO_MP4
                    url.substringBefore('?').endsWith(".ts", true) -> MimeTypes.VIDEO_MP2T
                    else -> MimeTypes.AUDIO_MPEG
                }
                mediaBuilder.setMimeType(remoteMime)
            }
            val media = mediaBuilder
                .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist("VOV Giao thông+").build())
                .build()
            player.setMediaItem(media)
            player.prepare()
            player.play()
            report("Đang mở: $title")
        } catch (ex: Exception) {
            report(ex.message ?: "Không thể phát luồng âm thanh")
        }
    }

    val colors = if (dark) darkColorScheme(
        primary = Cyan,
        onPrimary = Deep,
        primaryContainer = Color(0xFF183D43),
        onPrimaryContainer = Color(0xFFDDF7F2),
        secondary = Cyan,
        background = Color(0xFF0B1420),
        surface = Color(0xFF121F2D),
        surfaceVariant = Color(0xFF1B2C3B),
        onSurface = Color(0xFFEAF4F2),
        onSurfaceVariant = Color(0xFFA9BAB9),
        onBackground = Color(0xFFEAF4F2)
    ) else lightColorScheme(
        primary = Royal,
        onPrimary = Color.White,
        primaryContainer = Color(0xFFDDF3EF),
        onPrimaryContainer = Deep,
        secondary = Color(0xFFDF9A3C),
        background = Background,
        surface = Color.White,
        surfaceVariant = Color(0xFFEAF0F1),
        onSurface = TextDark,
        onSurfaceVariant = TextMuted,
        onBackground = TextDark,
        outlineVariant = Color(0xFFDCE5E6)
    )

    val navigationTabs = listOf(Tab.LIVE, Tab.SCHEDULE, Tab.DOWNLOADS, Tab.MORE)
    val isMoreSection = selectedTab == Tab.MORE || selectedTab == Tab.ACCOUNT || selectedTab == Tab.STORAGE
    val showBack = selectedTab == Tab.ACCOUNT || selectedTab == Tab.STORAGE
    val headerTitle = when (selectedTab) {
        Tab.LIVE -> "Radio trực tiếp"
        Tab.SCHEDULE -> "Lịch phát"
        Tab.DOWNLOADS -> "Tải xuống"
        Tab.ACCOUNT -> "Tài khoản VOV Media"
        Tab.STORAGE -> "Kho tệp & sao lưu"
        Tab.MORE -> "Khám phá"
    }
    val headerCaption = when (selectedTab) {
        Tab.LIVE -> "ÂM THANH TRÊN MỌI HÀNH TRÌNH"
        Tab.SCHEDULE -> "LỊCH PHÁT & CHƯƠNG TRÌNH"
        Tab.DOWNLOADS -> "NỘI DUNG ĐÃ LƯU OFFLINE"
        Tab.ACCOUNT -> "QUẢN LÝ PHIÊN TRUY CẬP"
        Tab.STORAGE -> "FILE, SAO LƯU & KHÔI PHỤC"
        Tab.MORE -> "TÀI KHOẢN & QUẢN LÝ ỨNG DỤNG"
    }

    MaterialTheme(colorScheme = colors) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (showBack) {
                            IconButton(
                                onClick = { selectTab(Tab.MORE) },
                                modifier = Modifier.size(42.dp)
                            ) {
                                Icon(Icons.Default.ArrowBack, contentDescription = "Quay lại", tint = MaterialTheme.colorScheme.onSurface)
                            }
                        } else {
                            Box(
                                Modifier
                                    .size(42.dp)
                                    .background(Deep, RoundedCornerShape(15.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Radio, contentDescription = null, tint = Cyan, modifier = Modifier.size(25.dp))
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "VOV GIAO THÔNG+",
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.35.sp
                            )
                            Text(
                                headerTitle,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = {
                                dark = !dark
                                prefs.edit().putBoolean("dark", dark).apply()
                            },
                            modifier = Modifier
                                .size(42.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                        ) {
                            Icon(
                                if (dark) Icons.Default.LightMode else Icons.Default.DarkMode,
                                contentDescription = "Đổi giao diện sáng hoặc tối",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .7f))
                }
            },
            bottomBar = {
                Column {
                    if (player != null) PlayerStrip(player)
                    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
                        Column {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .7f))
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface,
                                tonalElevation = 0.dp
                            ) {
                                navigationTabs.forEach { tab ->
                                    val icon = when (tab) {
                                        Tab.LIVE -> Icons.Default.Podcasts
                                        Tab.SCHEDULE -> Icons.Default.EventNote
                                        Tab.DOWNLOADS -> Icons.Default.Download
                                        Tab.MORE -> Icons.Default.GridView
                                        else -> Icons.Default.MoreHoriz
                                    }
                                    val selected = if (tab == Tab.MORE) isMoreSection else selectedTab == tab
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { selectTab(tab) },
                                        icon = {
                                            Icon(icon, contentDescription = tab.label, modifier = Modifier.size(22.dp))
                                        },
                                        label = {
                                            Text(
                                                tab.navLabel,
                                                fontSize = 10.sp,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        },
                                        alwaysShowLabel = true,
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        ) { insets ->
            Column(Modifier.fillMaxSize().padding(insets)) {
                Box(Modifier.weight(1f)) {
                    Tab.entries.filter { it in visitedTabs }.forEach { tab ->
                        Box(
                            Modifier
                                .then(if (selectedTab == tab) Modifier.fillMaxSize() else Modifier.size(0.dp))
                                .clipToBounds()
                        ) {
                            when (tab) {
                                Tab.SCHEDULE -> ScheduleScreen(
                                    onListen = listen,
                                    onDownload = download,
                                    report = report,
                                    onCopy = { url ->
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("VOV replay URL", url))
                                        report("Đã sao chép link phát lại")
                                    }
                                )
                                Tab.LIVE -> LiveScreen(onListen = listen)
                                Tab.DOWNLOADS -> DownloadsScreen(
                                    onListen = listen,
                                    report = report,
                                    active = selectedTab == tab
                                )
                                Tab.ACCOUNT -> AccountScreen(
                                    active = selectedTab == tab,
                                    confirmed = confirmedSession,
                                    onConfirmed = {
                                        confirmedSession = true
                                        prefs.edit().putBoolean("session_confirmed", true).apply()
                                        report("Đã ghi nhận phiên VOV Media. Quyền tải sẽ được máy chủ kiểm tra.")
                                        pending?.let { item ->
                                            pending = null
                                            download(item.url, item.title)
                                        }
                                    },
                                    onLogout = {
                                        confirmedSession = false
                                        prefs.edit().putBoolean("session_confirmed", false).apply()
                                        CookieManager.getInstance().removeAllCookies(null)
                                        CookieManager.getInstance().flush()
                                        report("Đã xóa phiên đăng nhập trên thiết bị")
                                    },
                                    report = report
                                )
                                Tab.MORE -> MoreScreen(
                                    onAccount = { selectTab(Tab.ACCOUNT) },
                                    onDataManagement = { selectTab(Tab.STORAGE) }
                                )
                                Tab.STORAGE -> DataManagementScreen(
                                    onListen = listen,
                                    report = report,
                                    active = selectedTab == tab
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreScreen(
    onAccount: () -> Unit,
    onDataManagement: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(listOf(Deep, Color(0xFF176B74))),
                        RoundedCornerShape(26.dp)
                    )
                    .padding(22.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Surface(color = Color.White.copy(alpha = .13f), shape = CircleShape) {
                        Text(
                            "KHÁM PHÁ VOV+",
                            color = Color.White,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                        )
                    }
                    Text(
                        "Mọi tiện ích,\nmột điểm chạm.",
                        color = Color.White,
                        fontSize = 25.sp,
                        lineHeight = 30.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        "Quản lý tài khoản, dữ liệu và lịch sử sử dụng của bạn.",
                        color = Color.White.copy(alpha = .78f),
                        fontSize = 12.sp
                    )
                }
            }
        }
        item { SectionTitle("Tài khoản", "Truy cập và quản lý dịch vụ VOV Media") }
        item {
            GlassCard(modifier = Modifier.clickable(onClick = onAccount)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(48.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.PersonOutline, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(23.dp))
                    }
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Tài khoản VOV Media", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("Đăng nhập và quản lý phiên truy cập nội dung", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { SectionTitle("Quản lý dữ liệu", "Kiểm soát nội dung đã lưu trên thiết bị") }
        item {
            GlassCard(modifier = Modifier.clickable(onClick = onDataManagement)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(48.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.FolderOpen, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(23.dp))
                    }
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Kho tệp & sao lưu", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("Mở, chia sẻ, xóa file; xuất ZIP hoặc khôi phục dữ liệu", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item {
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.TipsAndUpdates, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(11.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Trải nghiệm nghe liền mạch", fontWeight = FontWeight.Bold)
                        Text(
                            "Trình phát mini luôn nằm phía trên thanh điều hướng. Bạn có thể chuyển tab mà không làm gián đoạn âm thanh.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String? = null) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            title,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.35).sp,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (subtitle != null) {
            Text(
                subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.5.dp,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = .72f)
        ),
        content = { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(3.dp), content = content) }
    )
}

@Composable
private fun ChannelChips(selected: String, onSelected: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        VovData.channels
            .forEach { ch ->
                FilterChip(selected = selected == ch.id, onClick = { onSelected(ch.id) },
                    label = { Text(ch.name, maxLines = 1, fontSize = 12.sp) })
            }
    }
}

@Composable
private fun ScheduleScreen(
    onListen: (String, String) -> Unit,
    onDownload: (String, String) -> Unit,
    onCopy: (String) -> Unit,
    report: (String) -> Unit
) {
    val context = LocalContext.current
    var ch by remember { mutableStateOf("HN") }
    var date by remember { mutableStateOf(LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))) }
    var pasted by remember { mutableStateOf("") }
    val programs = remember(ch, date) { VovData.programs(context, ch, date) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SectionTitle("Lịch phát hôm nay", "Chọn khu vực và ngày để tìm chương trình phát lại")
                GlassCard {
                    Text("KHU VỰC PHÁT SÓNG", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    ChannelChips(ch) { ch = it }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .7f))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Ngày phát", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(VovData.dateLabel(date), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                DatePickerDialog(
                                    context,
                                    { _, y, m, d -> date = LocalDate.of(y, m + 1, d) },
                                    date.year, date.monthValue - 1, date.dayOfMonth
                                ).show()
                            },
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.CalendarMonth, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Đổi ngày")
                        }
                    }
                }
                GlassCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Có đường dẫn phát lại?", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text("Dán link M3U8 để nghe thử hoặc thêm vào hàng đợi tải.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                        }
                        Icon(Icons.Default.Link, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                    }
                    OutlinedTextField(
                        value = pasted,
                        onValueChange = { pasted = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("https://…/playlist.m3u8") },
                        minLines = 1,
                        maxLines = 2,
                        textStyle = MaterialTheme.typography.bodySmall,
                        shape = RoundedCornerShape(16.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onListen(pasted.trim(), "Nghe thử link đã dán") },
                            modifier = Modifier.weight(1f),
                            enabled = pasted.isNotBlank(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Nghe thử")
                        }
                        Button(
                            onClick = { onDownload(pasted.trim(), "Phát lại từ link đã dán") },
                            modifier = Modifier.weight(1f),
                            enabled = pasted.isNotBlank(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.Download, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Tải xuống")
                        }
                    }
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        SectionTitle("Chương trình", "Danh sách theo lịch của khu vực đã chọn")
                    }
                    Text("${programs.size} mục", color = MaterialTheme.colorScheme.primary,
                        fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (programs.isEmpty()) {
            item {
                GlassCard {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.EventBusy, null, Modifier.size(38.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("Chưa có lịch phát lại", fontWeight = FontWeight.Bold)
                        Text(
                            "Bạn có thể đổi khu vực hoặc ngày, hoặc nghe trực tiếp tại mục Radio.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        } else {
            items(programs, key = { "${it.start}-${it.title}" }) { program ->
                val replayAvailable = ch != "MK"
                val url = remember(ch, date, program) {
                    if (replayAvailable) VovData.link(ch, date, program) else ""
                }
                ProgramCard(
                    program = program,
                    isLive = VovData.isOnAir(date, program),
                    finished = VovData.isFinished(date, program),
                    canReplay = replayAvailable,
                    onCopy = { onCopy(url) },
                    onPlay = { onListen(url, program.title) },
                    onDownload = { onDownload(url, program.title) }
                )
            }
        }
        item {
            Text(
                "Lịch phát được hiển thị theo dữ liệu chương trình. Khả năng nghe lại và tải phụ thuộc việc VOV Media còn cung cấp nội dung.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ProgramCard(
    program: Program,
    isLive: Boolean,
    finished: Boolean,
    canReplay: Boolean = true,
    onCopy: () -> Unit,
    onPlay: () -> Unit,
    onDownload: () -> Unit
) {
    val statusLabel = when {
        isLive -> "ĐANG PHÁT"
        finished -> "ĐÃ PHÁT"
        else -> "SẮP PHÁT"
    }
    val statusColor = when {
        isLive -> Color(0xFFB83D45)
        finished -> Color(0xFF16845E)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusBackground = when {
        isLive -> Color(0xFFFFE8E8)
        finished -> Color(0xFFE2F5EC)
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                modifier = Modifier.width(62.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(program.start, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary)
                Text(program.end, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(
                Modifier.width(3.dp).height(52.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = .65f), RoundedCornerShape(50))
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(program.title, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Surface(color = statusBackground, shape = CircleShape) {
                    Text(statusLabel, color = statusColor, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                        letterSpacing = .4.sp, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .65f))
        Row(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onCopy, enabled = canReplay, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Sao chép link", modifier = Modifier.size(17.dp))
            }
            OutlinedButton(
                onClick = onPlay,
                modifier = Modifier.weight(1f),
                enabled = finished && canReplay,
                shape = RoundedCornerShape(13.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Default.PlayCircleOutline, null, Modifier.size(17.dp))
                Spacer(Modifier.width(4.dp))
                Text("Nghe thử", fontSize = 11.sp, maxLines = 1)
            }
            Button(
                onClick = onDownload,
                modifier = Modifier.weight(1f),
                enabled = finished && canReplay,
                shape = RoundedCornerShape(13.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Default.Download, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Tải xuống", fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun LiveScreen(onListen: (String, String) -> Unit) {
    val gradient = Brush.linearGradient(
        listOf(Color(0xFF102437), Color(0xFF155B68), Color(0xFF167C80))
    )
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        "VOV RADIO",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.5.sp
                    )
                    Text(
                        "Luôn đồng hành\ntrên mọi hành trình.",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 27.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        "Chọn kênh phát thanh phù hợp với khu vực của bạn.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(gradient, RoundedCornerShape(27.dp))
                        .padding(21.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(color = Color.White.copy(alpha = .14f), shape = CircleShape) {
                                Row(
                                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(Modifier.size(7.dp).background(Cyan, CircleShape))
                                    Spacer(Modifier.width(7.dp))
                                    Text("ON AIR", color = Color.White, fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Icon(Icons.Default.GraphicEq, null, tint = Cyan, modifier = Modifier.size(30.dp))
                        }
                        Text("Âm thanh giao thông\ntrên từng cung đường.", color = Color.White,
                            fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "Phát trực tiếp · Nghe nền khi khóa màn hình",
                            color = Color.White.copy(alpha = .78f),
                            fontSize = 11.sp
                        )
                        HorizontalDivider(color = Color.White.copy(alpha = .18f))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Podcasts, null, tint = Cyan, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(7.dp))
                            Text("4 kênh phát thanh", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            Spacer(Modifier.weight(1f))
                            Text("HLS / MP3", color = Color.White.copy(alpha = .7f), fontSize = 10.sp)
                        }
                    }
                }
                SectionTitle("Chọn kênh phát", "Phát trực tiếp theo khu vực")
            }
        }
        items(VovData.channels, key = { it.id }) { channel ->
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(54.dp).background(
                            MaterialTheme.colorScheme.primaryContainer,
                            RoundedCornerShape(18.dp)
                        ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Radio, null, tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(channel.name, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(channel.subtitle, fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(6.dp).background(Color(0xFF18A879), CircleShape))
                            Spacer(Modifier.width(6.dp))
                            Text("SẴN SÀNG PHÁT", fontSize = 9.sp,
                                color = Color(0xFF16845E), fontWeight = FontWeight.Bold,
                                letterSpacing = .55.sp)
                        }
                    }
                    FilledIconButton(
                        onClick = { onListen(channel.url, channel.subtitle) },
                        modifier = Modifier.size(46.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Nghe ${channel.name}",
                            modifier = Modifier.size(25.dp))
                    }
                }
            }
        }
        item {
            Text(
                "Lưu ý: nghe trực tiếp không đồng nghĩa ghi lại toàn bộ luồng phát sóng. Tính năng tải dành cho nội dung phát lại đã kết thúc.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DownloadsScreen(
    onListen: (String, String) -> Unit,
    report: (String) -> Unit,
    active: Boolean
) {
    var mediaDownloads by remember { mutableStateOf<List<Download>>(emptyList()) }

    DisposableEffect(Unit) {
        val manager = OfflineStore.manager
        val listener = object : androidx.media3.exoplayer.offline.DownloadManager.Listener {
            override fun onDownloadChanged(
                manager: androidx.media3.exoplayer.offline.DownloadManager,
                download: Download,
                finalException: Exception?
            ) {
                mediaDownloads = OfflineStore.downloads()
            }
            override fun onDownloadRemoved(
                manager: androidx.media3.exoplayer.offline.DownloadManager,
                download: Download
            ) {
                mediaDownloads = OfflineStore.downloads()
            }
        }
        manager.addListener(listener)
        onDispose { manager.removeListener(listener) }
    }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        while (true) {
            mediaDownloads = OfflineStore.downloads()
            delay(1000)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionTitle("Nội dung offline", "Quản lý chương trình đã lưu từ VOV Media")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    OfflineStore.pause(LocalContext.current)
                    report("Đã tạm dừng hàng đợi VOV Media")
                }) {
                    Icon(Icons.Default.Pause, null, Modifier.size(17.dp))
                    Text("Tạm dừng")
                }
                OutlinedButton(onClick = {
                    OfflineStore.resume(LocalContext.current)
                    report("Đã tiếp tục hàng đợi VOV Media")
                }) {
                    Icon(Icons.Default.PlayArrow, null, Modifier.size(17.dp))
                    Text("Tiếp tục")
                }
            }
        }

        if (mediaDownloads.isEmpty()) {
            item {
                GlassCard {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.CloudDownload, null, Modifier.size(42.dp),
                            tint = MaterialTheme.colorScheme.primary)
                        Text("Chưa có nội dung VOV Media", fontWeight = FontWeight.Bold)
                        Text(
                            "Chọn chương trình trong tab Lịch phát để lưu offline.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        items(mediaDownloads, key = { "media-${it.request.id}" }) { download ->
            val completed = download.state == Download.STATE_COMPLETED
            val label = when (download.state) {
                Download.STATE_COMPLETED -> "Đã hoàn tất · nghe offline"
                Download.STATE_DOWNLOADING -> "Đang tải"
                Download.STATE_QUEUED -> "Đang chờ"
                Download.STATE_STOPPED -> "Đã tạm dừng"
                Download.STATE_FAILED -> "Tải lỗi · kiểm tra quyền truy cập / kết nối"
                Download.STATE_REMOVING -> "Đang xóa"
                Download.STATE_RESTARTING -> "Đang tải lại"
                else -> "Đang chuẩn bị"
            }
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (completed) Icons.Default.CheckCircle else Icons.Default.Download,
                        null,
                        tint = if (completed) Color(0xFF15B78D) else MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Text(OfflineStore.title(download), fontWeight = FontWeight.Bold, maxLines = 2)
                        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (completed) {
                            val exportStatus = AudioExportState.status(LocalContext.current, download.request.id)
                            val exportLabel = when (exportStatus) {
                                "queued" -> "Đang chờ xuất file M4A…"
                                "exporting" -> "Đang tạo file M4A…"
                                "done" -> "Đã lưu: Download/VOV Giao Thong+"
                                "failed" -> "Xuất M4A lỗi: ${AudioExportState.error(LocalContext.current, download.request.id)}"
                                else -> "Đang chờ xuất file M4A"
                            }
                            Text(exportLabel, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Text(
                        if (completed) "100%" else if (download.percentDownloaded >= 0)
                            "${download.percentDownloaded.toInt()}%" else "…",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                LinearProgressIndicator(
                    progress = {
                        if (completed) 1f
                        else (download.percentDownloaded.coerceAtLeast(0f) / 100f).coerceIn(0f, 1f)
                    },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                Text(
                    if (completed) "${formatDownloadBytes(download.bytesDownloaded)} đã lưu · Hoàn tất"
                    else if (download.contentLength > 0L)
                        "${formatDownloadBytes(download.bytesDownloaded)} / ${formatDownloadBytes(download.contentLength)}"
                    else "${formatDownloadBytes(download.bytesDownloaded)} đã tải",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (completed) {
                        TextButton(onClick = {
                            onListen(download.request.uri.toString(), OfflineStore.title(download))
                        }) {
                            Icon(Icons.Default.PlayArrow, null); Text("Nghe offline")
                        }
                        val exportedUri = AudioExportState.uri(LocalContext.current, download.request.id)
                        if (exportedUri != null) {
                            TextButton(onClick = {
                                try {
                                    LocalContext.current.startActivity(Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(exportedUri, "audio/mp4")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    })
                                } catch (_: Exception) {
                                    report("Không tìm thấy ứng dụng mở file M4A")
                                }
                            }) {
                                Icon(Icons.Default.FolderOpen, null); Text("Mở file")
                            }
                        } else if (AudioExportState.status(LocalContext.current, download.request.id) !in setOf("queued", "exporting")) {
                            TextButton(onClick = {
                                AudioExportState.request(LocalContext.current, download, force = true)
                                report("Đã yêu cầu xuất file M4A")
                            }) {
                                Icon(Icons.Default.SaveAlt, null); Text("Xuất M4A")
                            }
                        }
                    }
                    if (download.state == Download.STATE_FAILED) {
                        TextButton(onClick = {
                            try {
                                OfflineStore.enqueue(LocalContext.current, download.request.uri.toString(), OfflineStore.title(download))
                            } catch (error: Exception) {
                                report(error.message ?: "Không thể tải lại")
                            }
                        }) {
                            Icon(Icons.Default.Refresh, null); Text("Thử lại")
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    val activeDownload = download.state == Download.STATE_DOWNLOADING ||
                        download.state == Download.STATE_QUEUED || download.state == Download.STATE_RESTARTING
                    TextButton(onClick = {
                        OfflineStore.remove(LocalContext.current, download.request.id)
                        report(if (activeDownload) "Đã hủy tác vụ tải" else "Đã yêu cầu xóa bản tải")
                    }) {
                        Icon(
                            if (activeDownload) Icons.Default.Close else Icons.Default.DeleteOutline,
                            null,
                            Modifier.size(18.dp)
                        )
                        Text(if (activeDownload) "Hủy" else "Xóa")
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountScreen(active: Boolean, confirmed: Boolean, onConfirmed: () -> Unit, onLogout: () -> Unit, report: (String) -> Unit) {
    val context = LocalContext.current
    var browserOpen by remember { mutableStateOf(false) }
    var currentUrl by remember { mutableStateOf("https://vovmedia.vn/login") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SectionTitle("Tài khoản VOV Media", "Đăng nhập trên trang chính thức để truy cập nội dung phát lại")
        Spacer(Modifier.height(16.dp))
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (confirmed) Icons.Default.VerifiedUser else Icons.Default.Lock, null,
                    tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(if (confirmed) "Đã ghi nhận phiên đăng nhập" else "Cần đăng nhập trước khi tải",
                        fontWeight = FontWeight.Bold)
                    Text(if (confirmed) "Phiên có thể hết hạn; VOV Media quyết định quyền truy cập."
                        else "Ứng dụng không đọc hoặc lưu mật khẩu của bạn.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(12.dp))
            Button(onClick = { browserOpen = !browserOpen }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Login, null)
                Spacer(Modifier.width(8.dp))
                Text(if (browserOpen) "Đóng trang đăng nhập" else "Mở VOV Media để đăng nhập")
            }
            if (confirmed) {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = { browserOpen = false; onLogout() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Đăng xuất và xóa cookie")
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (browserOpen) {
            GlassCard {
                Text("vovmedia.vn/login", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text("Hãy đăng nhập trong khung website dưới đây, rồi nhấn Xác nhận.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                AndroidView(factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val uri = request?.url ?: return true
                                val host = uri.host.orEmpty()
                                return if (uri.scheme == "https" && (host == "vovmedia.vn" || host.endsWith(".vovmedia.vn"))) {
                                    false
                                } else {
                                    // Never load untrusted websites inside the credential WebView.
                                    if (uri.scheme == "https") {
                                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                                    }
                                    true
                                }
                            }
                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (url != null) currentUrl = url
                            }
                        }
                        loadUrl("https://vovmedia.vn/login")
                    }
                }, modifier = Modifier.fillMaxWidth().height(370.dp), update = { view ->
                    if (active) {
                        if (view.visibility != View.VISIBLE) {
                            view.visibility = View.VISIBLE
                            view.onResume()
                        }
                    } else if (view.visibility != View.GONE) {
                        view.onPause()
                        view.visibility = View.GONE
                    }
                })
                Spacer(Modifier.height(12.dp))
                Button(onClick = {
                    val host = Uri.parse(currentUrl).host.orEmpty()
                    val cookies = CookieManager.getInstance().getCookie("https://vovmedia.vn")
                    if (host != "vovmedia.vn" || currentUrl.substringBefore('?').endsWith("/login")) {
                        report("Hãy hoàn thành đăng nhập và rời trang /login trước khi xác nhận.")
                    } else if (cookies.isNullOrBlank()) {
                        report("Không tìm thấy cookie phiên trên VOV Media. Hãy thử đăng nhập lại.")
                    } else {
                        CookieManager.getInstance().flush()
                        browserOpen = false
                        onConfirmed()
                    }
                }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Check, null)
                    Text(" Xác nhận đã đăng nhập")
                }
                Text("Lưu ý: đây là xác nhận phiên trình duyệt, chưa phải xác thực tài khoản qua API. " +
                    "Nếu máy chủ trả lỗi 401/403, hãy đăng nhập lại.",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(12.dp))
        GlassCard {
            Text("Quyền riêng tư", fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(7.dp))
            Text("• Tài khoản và mật khẩu nhập trực tiếp trên website VOV Media.\n" +
                "• Ứng dụng không thu thập mật khẩu. Cookie do WebView quản lý.\n" +
                "• Link phát lại và quyền truy cập do hệ thống VOV Media kiểm soát.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PlayerStrip(player: MediaController) {
    val context = LocalContext.current
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    var label by remember(player) { mutableStateOf(player.currentMediaItem?.mediaMetadata?.title?.toString().orEmpty()) }
    var error by remember(player) { mutableStateOf<String?>(null) }
    var expanded by remember(player) { mutableStateOf(false) }
    var position by remember(player) { mutableLongStateOf(player.currentPosition.coerceAtLeast(0L)) }
    var duration by remember(player) { mutableLongStateOf(player.duration.coerceAtLeast(0L)) }
    var timerEnd by remember { mutableLongStateOf(context.getSharedPreferences("vov_sleep_timer", Context.MODE_PRIVATE).getLong("end", 0L)) }
    var remaining by remember { mutableLongStateOf((timerEnd - System.currentTimeMillis()).coerceAtLeast(0L)) }
    var showTimer by remember { mutableStateOf(false) }
    var timerMinutes by remember { mutableFloatStateOf(30f) }

    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.coerceAtLeast(0L)
            delay(500)
        }
    }
    LaunchedEffect(timerEnd) {
        while (timerEnd > 0L) {
            val left = timerEnd - System.currentTimeMillis()
            remaining = left.coerceAtLeast(0L)
            if (left <= 0L) {
                player.pause()
                timerEnd = 0L
                context.getSharedPreferences("vov_sleep_timer", Context.MODE_PRIVATE).edit().remove("end").apply()
                break
            }
            delay(1000)
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                label = mediaItem?.mediaMetadata?.title?.toString().orEmpty()
                error = null
                position = 0L
                duration = player.duration.coerceAtLeast(0L)
            }
            override fun onPlayerError(playerError: androidx.media3.common.PlaybackException) {
                error = "Không phát được: ${playerError.errorCodeName}. Kiểm tra mạng / quyền truy cập."
            }
            override fun onPlaybackStateChanged(state: Int) {
                duration = player.duration.coerceAtLeast(0L)
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    if (label.isNotBlank() || error != null) {
        Surface(
            color = Deep,
            shape = RoundedCornerShape(20.dp),
            shadowElevation = 1.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .7f)),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).background(Cyan, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Deep)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (error == null) label else "Lỗi phát âm thanh", color = Color.White,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(error ?: if (playing) "Đang phát" else "Tạm dừng",
                            color = Cyan, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { expanded = !expanded }) {
                        Icon(if (expanded) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                            contentDescription = "Mở rộng trình phát", tint = Color.White)
                    }
                    IconButton(onClick = { if (playing) player.pause() else player.play() }) {
                        Icon(if (playing) Icons.Default.PauseCircle else Icons.Default.PlayCircle,
                            contentDescription = if (playing) "Tạm dừng" else "Phát", tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    IconButton(onClick = { player.stop(); player.clearMediaItems(); label = ""; error = null }) {
                        Icon(Icons.Default.Close, contentDescription = "Dừng nghe", tint = Color.White)
                    }
                }
                if (expanded) {
                    Spacer(Modifier.height(7.dp))
                    Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (duration > 0L && duration < 24L * 60L * 60L * 1000L) {
                        Slider(
                            value = position.coerceAtMost(duration).toFloat(),
                            onValueChange = { position = it.toLong() },
                            onValueChangeFinished = { player.seekTo(position.coerceIn(0L, duration)) },
                            valueRange = 0f..duration.toFloat(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(formatPlayerTime(position), color = Color.White.copy(alpha = .8f), fontSize = 11.sp)
                            Text(formatPlayerTime(duration), color = Color.White.copy(alpha = .8f), fontSize = 11.sp)
                        }
                    } else {
                        Text("Luồng trực tiếp · không hỗ trợ tua", color = Color.White.copy(alpha = .7f), fontSize = 11.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { player.seekBack() }, enabled = duration > 0L) {
                            Icon(Icons.Default.Replay10, null, tint = Color.White)
                        }
                        IconButton(onClick = { if (playing) player.pause() else player.play() }) {
                            Icon(if (playing) Icons.Default.PauseCircleFilled else Icons.Default.PlayCircleFilled,
                                null, tint = Cyan, modifier = Modifier.size(42.dp))
                        }
                        IconButton(onClick = { player.seekForward() }, enabled = duration > 0L) {
                            Icon(Icons.Default.Forward10, null, tint = Color.White)
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = .2f))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Bedtime, tint = Cyan, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Hẹn giờ tắt", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(if (timerEnd > 0L) "Còn lại ${formatPlayerTime(remaining)}" else "Chưa đặt hẹn giờ",
                                color = Cyan, fontSize = 11.sp)
                        }
                        TextButton(onClick = { showTimer = true }) { Text("Đặt giờ", color = Cyan) }
                        if (timerEnd > 0L) {
                            TextButton(onClick = {
                                timerEnd = 0L
                                context.getSharedPreferences("vov_sleep_timer", Context.MODE_PRIVATE).edit().remove("end").apply()
                                context.startService(Intent(context, AudioService::class.java).apply {
                                    action = AudioService.ACTION_CANCEL_SLEEP_TIMER
                                })
                            }) { Text("Hủy", color = Color.White) }
                        }
                    }
                }
            }
        }
    }
    if (showTimer) {
        AlertDialog(
            onDismissRequest = { showTimer = false },
            title = { Text("Hẹn giờ tắt phát") },
            text = {
                Column {
                    Text("Ứng dụng sẽ tự dừng phát sau thời gian đã chọn.")
                    Spacer(Modifier.height(12.dp))
                    Text("${timerMinutes.toInt()} phút", fontWeight = FontWeight.Bold,
                        color = Cyan)
                    Slider(value = timerMinutes, onValueChange = { timerMinutes = it },
                        valueRange = 5f..180f, steps = 34)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("5 phút", style = MaterialTheme.typography.labelSmall)
                        Text("180 phút", style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    timerEnd = System.currentTimeMillis() + timerMinutes.toLong() * 60_000L
                    context.getSharedPreferences("vov_sleep_timer", Context.MODE_PRIVATE).edit()
                        .putLong("end", timerEnd).apply()
                    context.startService(Intent(context, AudioService::class.java).apply {
                        action = AudioService.ACTION_SET_SLEEP_TIMER
                        putExtra(AudioService.EXTRA_DELAY_MS, timerMinutes.toLong() * 60_000L)
                    })
                    showTimer = false
                }) { Text("Bắt đầu đếm ngược") }
            },
            dismissButton = { TextButton(onClick = { showTimer = false }) { Text("Đóng") } }
        )
    }
}

private fun formatPlayerTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) "%02d:%02d:%02d".format(hours, minutes, seconds)
    else "%02d:%02d".format(minutes, seconds)
}


private fun formatDownloadBytes(bytes: Long): String {
    val value = bytes.coerceAtLeast(0L).toDouble()
    return when {
        value >= 1024.0 * 1024.0 * 1024.0 -> String.format("%.2f GB", value / (1024.0 * 1024.0 * 1024.0))
        value >= 1024.0 * 1024.0 -> String.format("%.1f MB", value / (1024.0 * 1024.0))
        value >= 1024.0 -> String.format("%.0f KB", value / 1024.0)
        else -> "$bytes B"
    }
}
