package ink.tooru.bicobico.content

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.clip
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import kotlinx.coroutines.delay
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import ink.tooru.bicobico.player.StereoTuning
import ink.tooru.bicobico.player.MIN_BRIGHTNESS
import ink.tooru.bicobico.data.Stream
import ink.tooru.bicobico.player.CDN_AUTO
import ink.tooru.bicobico.player.CDN_ORIGINAL
import ink.tooru.bicobico.player.cdnHost
import ink.tooru.bicobico.player.cdnLabel
import ink.tooru.bicobico.player.testCdn
import ink.tooru.bicobico.player.Playback
import ink.tooru.bicobico.player.AudioMode
import ink.tooru.bicobico.player.PictureRatio
import ink.tooru.bicobico.player.PictureFit
import ink.tooru.bicobico.player.PlayerSize
import ink.tooru.bicobico.player.ScreenLayout
import ink.tooru.bicobico.player.FocusPlayer
import ink.tooru.bicobico.player.ScreenGeometry
import ink.tooru.bicobico.player.SkipPolicy
import ink.tooru.bicobico.player.SkipMode
import ink.tooru.bicobico.player.TimelineOptions
import ink.tooru.bicobico.player.TopBarMode
import ink.tooru.bicobico.data.CommunitySource
import ink.tooru.bicobico.data.MarkKind
import ink.tooru.bicobico.data.sourceEndpoint
import com.pico.spatial.ui.design.menu.Menu

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import com.pico.spatial.ui.design.Switch
import com.pico.spatial.ui.design.PicoTheme
import kotlin.math.roundToInt

@Composable
internal fun Group(title: String,content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(),verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (title.isNotEmpty()) Text(title,color = secondary,fontSize = 15.sp)
        Column(Modifier.fillMaxWidth().background(Color.White.copy(if (primary.red > .5f) .08f else .24f),
            RoundedCornerShape(19.dp)).padding(horizontal = 12.dp,vertical = 5.dp),content = content)
    }
}

@Composable
private fun Separator() = Spacer(Modifier.fillMaxWidth().height(1.dp).background(primary.copy(.065f)))

@Composable
internal fun SettingHint(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    Text(text,modifier,color = primary.copy(alpha = .52f),fontSize = 13.sp,lineHeight = 19.sp,
        maxLines = maxLines,overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun Setting(name: String,enabled: Boolean,available: Boolean = true,hint: String? = null,change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 49.dp).then(if (available) Modifier.target { change(!enabled) } else Modifier).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = if (hint == null) 0.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(name,color = primary,fontSize = 16.sp)
            if (hint != null) SettingHint(hint)
        }
        Switch(checked = enabled,enabled = available,onCheckedChange = change,modifier = Modifier.size(48.dp,40.dp))
    }
}

@Composable
internal fun OptionGrid(labels: List<String>,current: Int,columns: Int,group: String = "",choose: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().background(primary.copy(.06f),RoundedCornerShape(16.dp)).padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        labels.indices.chunked(columns).forEach { indices ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                indices.forEach { i ->
                    val active = i == current
                    val shape = RoundedCornerShape(13.dp)
                    Box(Modifier.weight(1f).height(40.dp)
                        .semantics {
                            selected = active
                            if (group.isNotEmpty()) contentDescription = "$group ${labels[i]} 档"
                        }.choiceTarget(active,shape) { choose(i) },contentAlignment = Alignment.Center) {
                        Text(labels[i],color = if (active) primary else secondary,fontSize = 15.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                    }
                }
                repeat(columns-indices.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun <T> DropdownSetting(name: String, current: T, options: List<T>, label: (T) -> String, change: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(50.dp).padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(name,Modifier.weight(1f),fontSize = 16.sp,color = primary)
        Box {
            Row(Modifier.height(38.dp).widthIn(min = 94.dp,max = 152.dp)
                .background(primary.copy(.065f),RoundedCornerShape(11.dp))
                .semantics { contentDescription = "选择$name" }
                .target(RoundedCornerShape(11.dp)) { expanded = true }.padding(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp,Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                Text(label(current),Modifier.weight(1f,fill = false),fontSize = 15.sp,color = primary,
                    maxLines = 1,overflow = TextOverflow.Ellipsis)
                DropdownArrow(expanded)
            }
            if (expanded) PlayerPopup {
                Menu(positionProvider = if (LocalPlayerBar.current) toolbarMenuPosition() else panelMenuPosition(),
                    onDismissRequest = { expanded = false }) {
                    Column(Modifier.width(158.dp).heightIn(max = 308.dp).verticalScroll(rememberScrollState())) {
                        options.forEach { option ->
                            Choice(label(option),current == option) {
                                expanded = false
                                change(option)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun toolbarMenuPosition(): PopupPositionProvider {
    val gap = with(LocalDensity.current) { 42.dp.roundToPx() }
    return remember(gap) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                layoutDirection: LayoutDirection, popupContentSize: IntSize) =
                IntOffset(anchorBounds.right + gap,anchorBounds.bottom - popupContentSize.height)
        }
    }
}

@Composable
private fun ModeSetting(name: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(name,Modifier.padding(start = 4.dp),fontSize = 16.sp,color = primary)
        content()
    }
}

@Composable
private fun SliderSetting(name: String,value: Float,range: ClosedFloatingPointRange<Float>,
                          label: String = "${(value*100).roundToInt()}%",nameWidth: Dp = 46.dp,
                          labelWidth: Dp = 48.dp,change: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().height(50.dp),verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(name,Modifier.width(nameWidth),fontSize = 16.sp,color = primary,maxLines = 1)
        Slider(value = value,valueRange = range,onValueChange = change,
            modifier = Modifier.weight(1f).height(38.dp).semantics { contentDescription = name })
        Text(label,Modifier.width(labelWidth),fontSize = 14.sp,color = secondary,textAlign = TextAlign.End,maxLines = 1)
    }
}

/** Keep the slider still under the pointer. Only resize the spatial host on release. */
@Composable
internal fun WindowScale(name: String, height: Int, baseline: Int, range: IntRange,
                         resetText: String, reset: () -> Unit, scale: (Int) -> Unit) {
    var draft by remember(height,range) { mutableStateOf<Int?>(null) }
    val current = draft ?: height
    val step = (baseline * .1f).roundToInt()
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().height(44.dp),verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name,color = primary,fontSize = 16.sp)
            Slider(value = current.coerceIn(range).toFloat(),valueRange = range.first.toFloat()..range.last.toFloat(),
                enabled = range.last > range.first,
                onValueChange = { draft = it.roundToInt() },
                onValueChangeFinished = {
                    draft?.let { if (it != height) scale(it) }
                    draft = null
                },
                modifier = Modifier.weight(1f).height(42.dp).semantics { contentDescription = "${name}大小" })
            Text("${(100f*current/baseline).roundToInt()}%",Modifier.width(46.dp),
                fontSize = 15.sp,color = secondary,textAlign = TextAlign.End)
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            @Composable fun button(label: String, enabled: Boolean = true, action: () -> Unit) {
                val shape = RoundedCornerShape(13.dp)
                Box(Modifier.weight(1f).height(44.dp).background(primary.copy(.075f),shape)
                    .semantics { contentDescription = label + name }
                    .then(if (enabled) Modifier.target(shape,action) else Modifier),
                    contentAlignment = Alignment.Center) {
                    Text(label,fontSize = 15.sp,color = if (enabled) primary else secondary)
                }
            }
            button("缩小",height > range.first) { scale((height-step).coerceIn(range)) }
            button(resetText,action = reset)
            button("放大",height < range.last) { scale((height+step).coerceIn(range)) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.stepTarget(shape: RoundedCornerShape, advance: () -> Unit): Modifier {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val latestAdvance by rememberUpdatedState(advance)
    var repeating by remember { mutableStateOf(false) }
    LaunchedEffect(pressed,repeating) {
        if (!pressed) repeating = false
        else if (repeating) {
            while (true) {
                delay(100)
                latestAdvance()
            }
        }
    }
    // A recognized long press consumes the click, including the final release.
    return clip(shape).spatialHoverEffect().combinedClickable(
        interactionSource = interactions,indication = LocalIndication.current,role = Role.Button,
        onLongClick = { advance(); repeating = true },onClick = advance)
}

@Composable
private fun StepSetting(name: String,value: Int,range: IntRange,step: Int,label: String,change: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().height(53.dp),verticalAlignment = Alignment.CenterVertically) {
        Text(name,Modifier.weight(1f),color = primary,fontSize = 16.sp)
        Row(Modifier.width(151.dp).height(40.dp).background(primary.copy(.065f),RoundedCornerShape(11.dp))
            .padding(2.dp),verticalAlignment = Alignment.CenterVertically) {
            @Composable fun adjust(direction: Int) {
                val next = (value + direction*step).coerceIn(range)
                val enabled = value != next
                val shape = RoundedCornerShape(9.dp)
                Box(Modifier.size(38.dp,36.dp).background(if (enabled) Color.White.copy(.18f) else Color.Transparent,shape)
                    .semantics { contentDescription = (if (direction < 0) "减小" else "增大")+name }
                    .then(if (enabled) Modifier.stepTarget(shape) { change(next) } else Modifier),
                    contentAlignment = Alignment.Center) {
                    Text(if (direction < 0) "−" else "+",color = primary.copy(if (enabled) .86f else .28f),fontSize = 21.sp)
                }
            }
            adjust(-1)
            Text(label,Modifier.weight(1f),textAlign = TextAlign.Center,fontSize = 15.sp,color = primary,maxLines = 1)
            adjust(1)
        }
    }
}

@Composable
private fun SkipSettings(title: String, policy: SkipPolicy, change: (SkipPolicy) -> Unit) {
    Setting(title,policy.enabled) { change(policy.copy(enabled = it)) }
    if (!policy.enabled) return
    val modes = SkipMode.entries
    OptionGrid(modes.map { it.label },modes.indexOf(policy.mode),modes.size,title) {
        change(policy.copy(mode = modes[it]))
    }
    if (policy.mode == SkipMode.NONE) {
        SettingHint("仅显示标注，可点击标签手动跳转。",
            modifier = Modifier.padding(horizontal = 4.dp,vertical = 8.dp))
        return
    }
    Setting("提前提醒",policy.early) { change(policy.copy(early = it)) }
    if (policy.early) StepSetting("提前秒数",policy.seconds,1..15,1,"${policy.seconds} 秒") {
        change(policy.copy(seconds = it))
    }
}

@Composable
private fun SourceEditor(sources: List<CommunitySource>, index: Int, cancel: () -> Unit,
                         save: (CommunitySource) -> Unit) {
    val source = sources.getOrNull(index)
    var name by remember { mutableStateOf(source?.name.orEmpty()) }
    var address by remember { mutableStateOf(source?.endpoint?.toString().orEmpty()) }
    var enabled by remember { mutableStateOf(source?.enabled ?: true) }
    val focus = LocalFocusManager.current
    val endpoint = remember(address) { sourceEndpoint(address) }
    val duplicate = sources.indices.any { it != index && sources[it].endpoint == endpoint }
    Column(Modifier.fillMaxWidth().padding(vertical = 9.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (source == null) "添加来源" else "编辑来源",fontSize = 16.sp,color = primary)
        TextField(value = name,onValueChange = { name = it.lineSequence().first().take(40) },
            modifier = Modifier.fillMaxWidth(),placeholder = { Text("来源名称（可选）") })
        TextField(value = address,onValueChange = { address = it.trim() },
            modifier = Modifier.fillMaxWidth().heightIn(max = 108.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            placeholder = { Text("https://bsb.prts.cc") })
        val error = when {
            address.isNotEmpty() && endpoint == null -> "请填写 HTTPS 地址，不能包含账号、参数或片段。"
            duplicate -> "这个地址已添加，可在来源列表中启用。"
            else -> null
        }
        if (error == null) SettingHint("填写兼容空降助手的服务地址或 /api/skipSegments 接口地址。")
        else Text(error.orEmpty(),color = PicoTheme.colorScheme.error,fontSize = 14.sp)
        Setting("启用此来源",enabled) { enabled = it }
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp,Alignment.End)) {
            Action("取消") { focus.clearFocus(); cancel() }
            Action("保存",selected = true,enabled = endpoint != null && !duplicate) {
                if (endpoint != null && !duplicate) {
                    focus.clearFocus()
                    save(CommunitySource(name.trim().ifBlank { endpoint.host },endpoint,enabled))
                }
            }
        }
    }
}

@Composable
private fun SourceSettings(opts: PlaybackOptions) {
    val sources = opts.communitySources
    var editing by remember { mutableStateOf<Int?>(null) }
    fun replace(index: Int, source: CommunitySource) {
        opts.changeCommunitySources(sources.toMutableList().apply { set(index,source) })
    }
    Group("来源") {
        sources.forEachIndexed { index, source ->
            if (index > 0) Separator()
            if (editing == index) {
                key(index) {
                    SourceEditor(sources,index,{ editing = null }) {
                        replace(index,it)
                        editing = null
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(source.name,color = primary,fontSize = 16.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
                        SettingHint(source.endpoint.toString().removeSuffix("/api/skipSegments").removePrefix("https://"),
                            maxLines = 1)
                    }
                    Action("编辑",enabled = editing == null,
                        modifier = Modifier.semantics { contentDescription = "编辑来源 ${source.name}" }) { editing = index }
                    Switch(checked = source.enabled,onCheckedChange = { replace(index,source.copy(enabled = it)) },
                        modifier = Modifier.size(48.dp,40.dp).semantics { contentDescription = "启用来源 ${source.name}" })
                }
            }
        }
        if (sources.isNotEmpty()) Separator()
        if (editing == -1) {
            SourceEditor(sources,-1,{ editing = null }) {
                opts.changeCommunitySources(sources + it)
                editing = null
            }
        } else if (editing == null) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),verticalAlignment = Alignment.CenterVertically) {
                val status = when {
                    !opts.timeline.community.enabled -> "空降助手已关闭"
                    sources.none { it.enabled } -> "未启用任何来源"
                    else -> "已启用 ${sources.count { it.enabled }} 个来源"
                }
                SettingHint(status,Modifier.weight(1f))
                Action("添加来源",selected = true) { editing = -1 }
            }
        }
    }
}

@Composable
private fun TimelineSettings(opts: PlaybackOptions, openCommunitySettings: () -> Unit) {
    val options = opts.timeline
    Group("章节与进度") {
        Setting("视频章节",options.chapters) { opts.timeline = options.copy(chapters = it) }
        Separator()
        DropdownSetting("顶部进度条",options.top,TopBarMode.entries,{ it.label }) {
            opts.timeline = options.copy(top = it)
        }
        Separator()
        Setting("显示顶部标签",opts.showTopLabels,change = opts::changeTopLabels)
    }
    Group("官方") {
        SkipSettings("跳过片头片尾",options.official) { opts.timeline = options.copy(official = it) }
    }
    Group("社区标注") {
        SkipSettings("空降助手",options.community) { opts.timeline = options.copy(community = it) }
        if (options.showSourcePreference && opts.communitySources.any { it.enabled }) {
            Separator()
            Setting("优先使用空降助手的片头片尾数据",options.preferCommunity,
                hint = "片头和片尾分别选择，缺少时使用另一来源。") {
                opts.timeline = options.copy(preferCommunity = it)
            }
        }
        Separator()
        Row(Modifier.fillMaxWidth().height(49.dp).target { openCommunitySettings() }.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("来源与类型",Modifier.weight(1f),color = primary,fontSize = 16.sp)
            val count = opts.communitySources.count { it.enabled }
            Text("${count} 个来源 · ${options.categories.size} 种类型",color = secondary,fontSize = 14.sp)
            Box(Modifier.rotate(-90f)) { DropdownArrow(false) }
        }
    }
}

@Composable
internal fun CommunitySettings(opts: PlaybackOptions) {
    val options = opts.timeline
    SourceSettings(opts)
    if (opts.communitySources.any { it.enabled && it.endpoint == CommunitySource.default.endpoint } &&
        opts.communitySources.any { it.enabled && it.endpoint == CommunitySource.backup.endpoint }) {
        SettingHint("主站查询失败时自动切换到备用站。其他已启用的来源独立查询。",Modifier.padding(horizontal = 4.dp))
    }
    SettingHint("空降助手开启后只查询已启用的来源，不携带登录信息。",Modifier.padding(horizontal = 4.dp))
    Group("类型") {
        TimelineOptions().categories.forEach { kind ->
            Setting(if (kind == MarkKind.HIGHLIGHT) "高光 · 仅定位" else kind.label,
                kind in options.categories) { on ->
                opts.timeline = options.copy(categories = if (on) options.categories + kind else options.categories - kind)
            }
        }
    }
}

@Composable
private fun DanmakuColorSetting(name: String, current: DanmakuColor, select: (DanmakuColor) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
            Text(name,Modifier.weight(1f),color = primary,fontSize = 16.sp)
            Text(current.label,color = secondary,fontSize = 14.sp)
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            DanmakuColor.entries.forEach { color ->
                val active = current == color
                Box(Modifier.weight(1f).height(40.dp)
                    .semantics { contentDescription = "$name ${color.label}"; selected = active }
                    .target(CircleShape) { select(color) },contentAlignment = Alignment.Center) {
                    Box(Modifier.size(32.dp)
                        .then(if (active) Modifier.border(2.dp,pink,CircleShape) else Modifier)
                        .padding(4.dp).background(Color(color.argb),CircleShape)
                        .border(1.dp,primary.copy(.18f),CircleShape))
                }
            }
        }
    }
}

@Composable
internal fun DanmakuSettings(opts: PlaybackOptions, popup: Boolean = false) {
    val alpha by opts.alpha
    val font by opts.font
    val lines by opts.lines
    val style = opts.danStyle
    val controls: @Composable ColumnScope.() -> Unit = {
        Setting("显示弹幕",opts.dan.value) { opts.dan.value = it }
        Separator()
        Setting("空间弹幕",opts.spatialDan) { opts.spatialDan = it }
        Separator()
        StepSetting("不透明度",(alpha*100).roundToInt(),15..100,5,"${(alpha*100).roundToInt()}%") { opts.alpha.floatValue = it/100f }
        Separator()
        StepSetting("字号",font.roundToInt(),14..34,1,"${font.roundToInt()} sp") { opts.font.floatValue = it.toFloat() }
        Separator()
        StepSetting("显示区域",lines,1..10,1,"$lines 行") { opts.lines.intValue = it }
        Separator()
        StepSetting("滚动时长",opts.danDuration,4000..14000,500,"${opts.danDuration/1000f} 秒") { opts.danDuration = it }
        Separator()
        StepSetting("弹幕行间距",style.spacing,DanmakuStyle.spacingRange,1,"${style.spacing} dp") {
            opts.danStyle = style.copy(spacing = it)
        }
        Box(Modifier.fillMaxWidth().background(Color(0xFF565A63),RoundedCornerShape(12.dp))
            .padding(vertical = 10.dp),contentAlignment = Alignment.Center) {
            BulletText("弹幕效果预览",font,alpha,style)
        }
        DanmakuColorSetting("填充颜色",style.fill) { opts.danStyle = style.copy(fill = it) }
        Separator()
        DanmakuColorSetting("描边颜色",style.outline) { opts.danStyle = style.copy(outline = it) }
        Separator()
        StepSetting("描边粗细",style.strokeHalfDp,DanmakuStyle.strokeRange,1,
            if (style.strokeHalfDp == 0) "关闭" else "${style.strokeDp} dp") {
            opts.danStyle = style.copy(strokeHalfDp = it)
        }
    }
    if (popup) Column(Modifier.fillMaxWidth(),content = controls) else Group("",controls)
    SettingsReset {
        opts.dan.value = true
        opts.alpha.floatValue = DanmakuDefaults.OPACITY
        opts.font.floatValue = DanmakuDefaults.FONT
        opts.lines.intValue = DanmakuDefaults.LINES
        opts.danDuration = DanmakuDefaults.DURATION
        opts.danStyle = DanmakuStyle()
        opts.spatialDan = DanmakuDefaults.SPATIAL
    }
}

@Composable
private fun CdnSettings(stream: Stream, selected: Int, select: (Int) -> Unit) {
    val urls = remember(stream) { listOf(stream.url) + stream.videoBackup }
    val labels = remember(urls) { urls.mapIndexed { i,url -> cdnLabel(i,cdnHost(url)) } }
    val options = listOf(CDN_AUTO,CDN_ORIGINAL) + urls.indices.drop(1)
    fun label(index: Int) = when (index) {
        CDN_ORIGINAL -> "原始主线"
        CDN_AUTO -> "自动优选"
        else -> labels.getOrNull(index) ?: "原始主线"
    }
    var testing by remember(stream) { mutableStateOf(false) }
    val results = remember(stream) { mutableStateMapOf<Int,Long>() }
    LaunchedEffect(stream,testing) {
        if (!testing) return@LaunchedEffect
        results.clear()
        try {
            for ((index,url) in urls.withIndex()) results[index] = testCdn(url)
        } finally {
            testing = false
        }
    }
    Group("CDN 线路") {
        DropdownSetting("视频线路",selected,options,::label,select)
        SettingHint(when (selected) {
            CDN_AUTO -> "缓冲不足时自动尝试更快的同画质线路"
            CDN_ORIGINAL -> "优先使用原始地址，连接失败时重试备用线路"
            else -> "优先使用所选备用线路，仅对当前视频生效"
        },Modifier.padding(horizontal = 4.dp,vertical = 5.dp))
        Separator()
        Row(Modifier.fillMaxWidth().height(44.dp).target { testing = !testing }.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(if (testing) "停止测速" else "一键测速",Modifier.weight(1f),color = pink,fontSize = 16.sp)
            Text("每条最多 1 MiB",fontSize = 13.sp,color = secondary)
        }
        if (testing || results.isNotEmpty()) labels.forEachIndexed { index,line ->
            val speed = results[index]
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp,vertical = 5.dp)) {
                Text(line,Modifier.weight(1f),color = primary,fontSize = 14.sp)
                Text(when {
                    speed == null -> if (testing) "测试中…" else "未测试"
                    speed <= 0 -> "连接失败"
                    else -> java.lang.String.format(java.util.Locale.ROOT,"%.2f MB/s",speed/8e6)
                },color = secondary,fontSize = 14.sp)
            }
        }
    }
}

@Composable
internal fun PlaybackSettings(panels: PlayerPanels,category: Int,framing: VideoFraming,layout: PlayerSize,geometry: ScreenGeometry,
    preferredAspect: Float,p: Playback?,live: Boolean,opts: PlaybackOptions,stereo: Boolean,
    active: Boolean, changeStereo: (Boolean) -> Unit, changeAudio: (AudioMode) -> Unit,
    stream: Stream?, cdnPreference: Int, selectLine: (Int) -> Unit,
    feed: WatchFeed?,openCommunitySettings: () -> Unit) {
    if (category == 1) {
        DanmakuSettings(opts)
        return
    }
    when (category) {
        0 -> {
            Group("画面与声音") {
                WindowScale(if (panels.focused) "聚焦窗口" else "播放窗口",layout.height,panels.homeSize.height,
                    PlayerSize.MIN..PlayerSize.maxHeight(framing.draggedAspect ?: preferredAspect),
                    "还原",{ framing.reset(panels) }) { framing.scale(panels,it) }
                SettingHint("首次聚焦沿用当前大小。调整后，普通和聚焦模式分别记住缩放比例。")
                Separator()
                CinemaOptions(geometry,panels.focused)
                Separator()
                DropdownSetting<PictureRatio?>("窗口比例",framing.ratio.takeIf { framing.draggedAspect == null },
                    PictureRatio.entries,{ it?.label ?: "手动" }) { if (it != null) framing.selectRatio(it) }
                Separator()
                if (feed == null) {
                    DropdownSetting("播放控制样式",opts.multiLineControls,listOf(false,true),
                        { if (it) "多行" else "单行" },opts::changeControlStyle)
                    Separator()
                }
                ModeSetting("画面显示") {
                    OptionGrid(PictureFit.entries.map { it.label },framing.fit.ordinal,3) {
                        framing.fit = PictureFit.entries[it]
                    }
                }
                Separator()
                SliderSetting("亮度",opts.brightness,MIN_BRIGHTNESS..1f) { opts.brightness = it }
                if (p != null) {
                    Separator()
                    SliderSetting("音量",if (p.muted) 0f else p.volume,0f..1f) { p.adjustVolume(it) }
                }
                Separator()
                VerticalGestureSettings()
                Separator()
                DropdownSetting("音频模式",opts.audioMode,AudioMode.entries,{ it.label },changeAudio)
                if (opts.audioMode != AudioMode.OFF) {
                    SettingHint(when {
                        p?.audioMode == AudioMode.OFF -> "当前使用普通音频，重新选择可重试"
                        opts.audioMode == AudioMode.AMBIENT -> "声场随头部转动而变化"
                        else -> "声音跟随播放窗口的位置"
                    },Modifier.padding(start = 4.dp,end = 4.dp,bottom = 8.dp))
                }
                Separator()
                Setting("评论和弹幕输入时自动暂停",opts.pauseOnInput) { opts.pauseOnInput = it }
                if (!live && feed == null) {
                    Separator()
                    Setting("自动播放下一条",opts.autoNext) { opts.autoNext = it }
                }
                if (!live) {
                    Separator()
                    AutoClosePlayerSetting()
                }
            }
            if (!live && stream?.audio != null) CdnSettings(stream,cdnPreference,selectLine)
            if (!live && p != null) {
                Text("倍速",color = secondary,fontSize = 15.sp)
                val speeds = listOf(.5f,.75f,1f,1.25f,1.5f,1.75f,2f,3f)
                OptionGrid(speeds.map { it.toString().removeSuffix(".0")+"×" },speeds.indexOf(p.speed),4) {
                    p.changeSpeed(speeds[it])
                    opts.normalSpeed = p.speed
                }
            }
        }
        2 -> {
            Group("") {
                Setting("锁定播放控制",panels.locked) { panels.locked = it }
            }
            if (panels.locked) return
            if (!live) TimelineSettings(opts,openCommunitySettings)
            Group("") {
                val automatic = CinemaSettings.screen != ScreenLayout.FLAT
                Setting("侧面板倾斜",automatic || opts.tiltEnabled,available = !automatic,
                    hint = if (automatic) "当前大屏布局自动调整倾斜角度" else null) { opts.tiltEnabled = it }
                if (opts.tiltEnabled && !automatic) {
                    Separator()
                    StepSetting("倾斜角度",opts.tiltDegrees,panelTiltRange,1,"${opts.tiltDegrees}°") {
                        opts.tiltDegrees = it
                    }
                }
                Separator()
                StepSetting("底栏倾角",opts.playerBarTiltDegrees,playerBarTiltRange,1,
                    "${opts.playerBarTiltDegrees}°") {
                    opts.playerBarTiltDegrees = it
                }
            }
            if (panels.focused) SettingHint("退出聚焦模式后将显示侧面板",Modifier.padding(horizontal = 4.dp))
            if (!live) {
                Text("长按快进",color = secondary,fontSize = 15.sp)
                val options = listOf(1.5f,2f,3f)
                OptionGrid(listOf("1.5×","2×","3×"),options.indexOf(opts.holdSpeed),3) { opts.holdSpeed = options[it] }
            }
            SettingHint(if (live) "双击播放或暂停。"
                else "单击显隐控制栏，双击播放或暂停，横向拖动预览进度。",
                Modifier.padding(horizontal = 4.dp))
        }
        3 -> {
            Group("") {
                Setting("实时转 3D",stereo,active || stereo,change = changeStereo)
                Separator()
                ModeSetting("推理模式") {
                    DepthMode(opts)
                    SettingHint("均衡模式兼顾功耗和速度。性能模式优先提高深度更新速度，设备过热时会自动降档。",Modifier.padding(horizontal = 4.dp))
                }
            }
            Group("立体效果") {
                StereoSliders(opts.tuningState,opts)
                SettingHint("虚化让边缘失焦，羽化控制边缘逐渐变透明的范围。",
                    Modifier.padding(start = 4.dp,end = 4.dp,bottom = 8.dp))
                Separator()
                Setting("交换左右眼",opts.flip) { opts.flip = it }
            }
            SettingHint("建议从轻微开始。如有重影、头晕或眼部不适，请关闭实时 3D。",Modifier.padding(horizontal = 4.dp))
            if (stereo && p?.depthReady == false) SettingHint("正在计算深度…",Modifier.padding(horizontal = 4.dp))
        }
    }
    SettingsReset {
        when (category) {
            0 -> {
                framing.reset(panels,bothModes = true)
                CinemaSettings.selectScreen(ScreenLayout.FLAT)
                CinemaSettings.selectFacing(false)
                CinemaSettings.selectPlayer(FocusPlayer.INTERNAL)
                CinemaSettings.selectVerticalGestures(VerticalGestures())
                CinemaSettings.selectAutoClosePlayer(true)
                opts.brightness = 1f
                opts.autoNext = false; opts.pauseOnInput = true; opts.normalSpeed = 1f; p?.adjustVolume(1f)
                if (!live) { p?.changeSpeed(1f); selectLine(CDN_AUTO) }
            }
            2 -> { opts.holdSpeed = 2f; opts.tiltEnabled = false; opts.tiltDegrees = DEFAULT_PANEL_TILT
                opts.playerBarTiltDegrees = DEFAULT_PLAYER_BAR_TILT
                if (!live) opts.timeline = TimelineOptions() }
            3 -> opts.resetStereo()
        }
    }
}

@Composable
private fun SettingsReset(reset: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(48.dp).background(Color.White.copy(.23f),RoundedCornerShape(24.dp))
        .target(RoundedCornerShape(24.dp),reset),contentAlignment = Alignment.Center) {
        Text("重置",color = PicoTheme.colorScheme.error,fontWeight = FontWeight.Medium,fontSize = 17.sp)
    }
}

// A drag callback may survive recomposition. Merge each edit with the current settings.
internal class StereoEdits(state: MutableState<StereoTuning>) {
    private val current = state
    fun strength(value: Float) { current.value = current.value.copy(disparity = value.roundToInt()/10000f) }
    fun depth(value: Float) { current.value = current.value.copy(depth = (value*100).roundToInt()/100f) }
    fun pop(value: Float) { current.value = current.value.copy(pop = (value*100).roundToInt()/100f) }
}

@Composable
internal fun StereoSliders(state: MutableState<StereoTuning>, video: PlaybackOptions? = null, compact: Boolean = false) {
    val edits = remember(state) { StereoEdits(state) }
    val tuning by state
    val panel = video != null && !compact
    @Composable
    fun control(title: String, value: Float, range: ClosedFloatingPointRange<Float>, label: String,
                first: Boolean = false, update: (Float) -> Unit) {
        if (panel) {
            if (!first) Separator()
            SliderSetting(title,value,range,label,nameWidth = 68.dp,labelWidth = 84.dp,change = update)
            return
        }
        Row(Modifier.fillMaxWidth().height(if (compact) 40.dp else 44.dp),verticalAlignment = Alignment.CenterVertically) {
            Text(title,Modifier.width(if (compact) 60.dp else 66.dp),fontSize = if (compact) 14.sp else 15.sp,color = primary)
            Slider(value = value,valueRange = range,onValueChange = update,
                modifier = Modifier.weight(1f).height(38.dp).semantics { contentDescription = title })
            Text(label,Modifier.width(if (compact) 78.dp else 90.dp),fontSize = 13.sp,color = secondary,textAlign = TextAlign.End)
        }
    }
    val strength = (tuning.disparity * 10000).roundToInt()
    val level = when {
        strength == 0 -> "关闭"
        strength < 55 -> "轻微"
        strength < 85 -> "标准"
        strength < 125 -> "较强"
        strength < 175 -> "强烈"
        else -> "极强"
    }
    Column {
        control("立体强度",strength.toFloat(),0f..200f,"$level ${strength/100}.${(strength/10)%10}${strength%10}%",first = true) {
            edits.strength(it)
        }
        control("景深",tuning.depth,0f..2f,"${(tuning.depth*100).roundToInt()}%") {
            edits.depth(it)
        }
        val pop = (tuning.pop*100).roundToInt()
        control("出屏程度",tuning.pop,-1f..1f,when {
            pop > 0 -> "向外 $pop%"
            pop < 0 -> "向内 ${-pop}%"
            else -> "居中"
        }) { edits.pop(it) }
        if (video != null) {
            fun percent(value: Float) = if (value == 0f) "关闭" else "${(value*100).roundToInt()}%"
            control("边缘虚化",video.edgeBlur,0f..1f,percent(video.edgeBlur)) {
                video.edgeBlur = (it*100).roundToInt()/100f
            }
            control("边缘羽化",video.edgeFeather,0f..1f,percent(video.edgeFeather)) {
                video.edgeFeather = (it*100).roundToInt()/100f
            }
        }
        if (strength >= 175) {
            val warning = "极强为实验效果，出现重影时请降低强度。"
            if (panel) SettingHint(warning,Modifier.padding(start = 4.dp,end = 4.dp,bottom = 6.dp))
            else Text(warning,color = secondary,fontSize = 13.sp)
        }
    }
}
