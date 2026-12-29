@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.yiyinji.player.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private val GUIDE_GREEN = Color(0xFF2E9E5B)
private val GUIDE_AMBER = Color(0xFFD97706)

// =========================================================================
// 首次启动 4 页滑动欢迎引导（Material 3 Minimal）
// =========================================================================

private data class OnboardingSlide(
    val icon: ImageVector,
    val badge: String,
    val title: String,
    val subtitle: String,
    val bullets: List<Pair<String, String>>,
)

private val ONBOARDING_SLIDES = listOf(
    OnboardingSlide(
        icon = Icons.Default.MusicNote,
        badge = "欢迎使用",
        title = "纯净本地与 WebDAV 音频播放器",
        subtitle = "译音姬专注本地与自建远程音频收听，并集成离线日语识别与 AI 双语字幕辅助。",
        bullets = listOf(
            "纯本机隐私" to "音频目录、WebDAV 凭证与 AI 密钥均仅保存在你的设备本地。",
            "灵活多来源" to "支持手机文件夹授权（SAF）、系统音频库以及标准 WebDAV。",
            "离线识别 + AI 精翻" to "语音转写完全在本地运行，再由你自配的 AI 接口精翻双语。",
        ),
    ),
    OnboardingSlide(
        icon = Icons.Default.FolderOpen,
        badge = "第 1 步 · 导入音频",
        title = "把你的音频目录加入媒体库",
        subtitle = "任意选择一种或多种方式，马上就能开始收听：",
        bullets = listOf(
            "本地文件夹（推荐）" to "每个子文件夹自动识别为专辑，cover/folder 图片自动作封面。",
            "外挂字幕即开即用" to "同目录同名 .lrc / .vtt / .srt 会自动加载，无需额外配置。",
            "WebDAV 远程源" to "挂载 Alist、OpenList、NAS 或网盘 WebDAV，直接在线流畅播放。",
        ),
    ),
    OnboardingSlide(
        icon = Icons.Default.AutoAwesome,
        badge = "第 2 步 · 生成双语字幕",
        title = "两项准备，解锁一键 AI 双语字幕",
        subtitle = "如果音频还没有字幕，只需在「设置」中完成一次性准备：",
        bullets = listOf(
            "下载离线语音模型" to "日常首选 Parakeet 极速模型（约 626 MB），也支持本地文件夹导入。",
            "填写 AI API Key" to "支持 DeepSeek 及任意 OpenAI 兼容接口，可一键测试连通性。",
            "后台队列管理" to "在专辑页点单曲翻译或「整辑翻译」，进度在「翻译」Tab 集中查看。",
        ),
    ),
    OnboardingSlide(
        icon = Icons.Default.Headphones,
        badge = "准备就绪",
        title = "开始你的沉浸式收听之旅",
        subtitle = "你可以现在导入第一个音频文件夹，或随时在媒体库右上角「？」与设置页重看使用指引。",
        bullets = listOf(
            "播放页丰富控制" to "支持双语/中/日切换、字号缩放、时间轴偏移、倍速与声道互换。",
            "字幕永久保留" to "翻译好的双语字幕独立本地保存，并支持一键导出 .lrc 文件。",
        ),
    ),
)

@Composable
fun OnboardingOverlay(
    onFinish: () -> Unit,
    onFinishAndAddLocal: () -> Unit,
    onFinishAndOpenGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pagerState = rememberPagerState(pageCount = { ONBOARDING_SLIDES.size })
    val scope = rememberCoroutineScope()
    val isLastPage = pagerState.currentPage == ONBOARDING_SLIDES.lastIndex

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            // 顶部：步骤计数 + 跳过
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${pagerState.currentPage + 1} / ${ONBOARDING_SLIDES.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                if (!isLastPage) {
                    TextButton(onClick = onFinish) {
                        Text("跳过")
                    }
                } else {
                    Spacer(Modifier.height(40.dp))
                }
            }

            // 中部可滑动内容区
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) { page ->
                val slide = ONBOARDING_SLIDES[page]
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = slide.icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                    ) {
                        Text(
                            text = slide.badge,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = slide.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = slide.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(22.dp))

                    SettingsGroupCard {
                        slide.bullets.forEachIndexed { idx, (head, body) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 6.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = head,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = body,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (idx < slide.bullets.lastIndex) {
                                SettingsGroupDivider(indent = 30.dp)
                            }
                        }
                    }

                    // 末页快捷启动动作区
                    if (page == ONBOARDING_SLIDES.lastIndex) {
                        Spacer(Modifier.height(20.dp))
                        Button(
                            onClick = onFinishAndAddLocal,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("立即选择本地音频文件夹")
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            FilledTonalButton(
                                onClick = onFinishAndOpenGuide,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Text("去完成配置")
                            }
                            OutlinedButton(
                                onClick = onFinish,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Text("先逛逛媒体库")
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // 底部指示点 + 翻页控制
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (pagerState.currentPage > 0) {
                    TextButton(
                        onClick = {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                        },
                    ) { Text("上一步") }
                } else {
                    Spacer(Modifier.width(64.dp))
                }

                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(ONBOARDING_SLIDES.size) { index ->
                        val selected = pagerState.currentPage == index
                        val dotWidth by animateDpAsState(
                            targetValue = if (selected) 22.dp else 7.dp,
                            label = "onboarding_dot",
                        )
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 3.dp)
                                .height(7.dp)
                                .width(dotWidth)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                ),
                        )
                    }
                }

                if (!isLastPage) {
                    Button(
                        onClick = {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                        },
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("下一步") }
                } else {
                    TextButton(onClick = onFinish) {
                        Text("进入应用", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

// =========================================================================
// 常驻「使用指引与常见问题」二级页（含实时配置检查清单 + 教程 + FAQ）
// =========================================================================

private data class GuideStepSpec(
    val number: String,
    val icon: ImageVector,
    val title: String,
    val description: String,
    val tips: String,
)

private val GUIDE_STEPS = listOf(
    GuideStepSpec(
        number = "01",
        icon = Icons.Default.FolderOpen,
        title = "导入音频目录（本地或 WebDAV）",
        description = "在「媒体库」点右上角文件夹/云朵图标，或进入「设置 → 本地媒体库 / WebDAV 远程源」添加目录。",
        tips = "支持 mp3 / wav / flac / m4a / aac / ogg / opus 等格式；子文件夹自动归为专辑；同目录内 cover / folder / front 图片自动作封面，同名 .lrc / .vtt / .srt 字幕自动加载。",
    ),
    GuideStepSpec(
        number = "02",
        icon = Icons.Default.Memory,
        title = "准备离线日语语音模型（仅需一次）",
        description = "进入「设置 → 本地语音识别模型」，一键下载开源模型，或把电脑下好的模型文件夹直接本地导入。",
        tips = "日常清晰日语优先选 Parakeet 极速模型（约 626 MB，速度快发热低）；耳语、轻气声场景可选 Anime Whisper。语音识别全程在本机完成。",
    ),
    GuideStepSpec(
        number = "03",
        icon = Icons.Default.AutoAwesome,
        title = "填写自己的 AI 翻译 API Key",
        description = "进入「设置 → AI 翻译接口」，选择常用服务商预设或自定义 OpenAI 兼容地址，填入你的 API Key 并点「测试连通性」。",
        tips = "密钥仅保存于本机。可按需调节并发数（1–8）和「第二遍整段润色」以提升上下文称呼一致性。",
    ),
    GuideStepSpec(
        number = "04",
        icon = Icons.Default.Subtitles,
        title = "一键生成双语字幕并沉浸收听",
        description = "打开专辑点单曲右侧翻译图标或顶部「整辑翻译」，在「翻译」Tab 查看进度；完成后直接点播放即可同步双语字幕。",
        tips = "播放页支持双语/中/日切换、字号缩放、时间轴微调、倍速、左右声道互换、睡眠定时与一键导出 .lrc 到系统下载目录。",
    ),
)

private data class GuideFaqItem(
    val question: String,
    val answer: String,
)

private val GUIDE_FAQS = listOf(
    GuideFaqItem(
        question = "添加了本地文件夹，但看不到专辑或封面怎么办？",
        answer = "请确认文件夹内包含常见音频文件（mp3/wav/flac/m4a/aac/ogg/opus 等）。每个包含音频的子文件夹会自动识别为一张专辑；将封面图片命名为 cover.jpg、folder.png 或放在同目录即可自动读取。添加后可点击媒体库右上角刷新按钮重新扫描。",
    ),
    GuideFaqItem(
        question = "音频本身已经带有 .lrc / .srt / .vtt 字幕，还需要配模型和 API Key 吗？",
        answer = "不需要。只要在「设置 → 播放与字幕」中保持「自动加载同目录外挂字幕」开启，播放同目录同名字幕的本地或 WebDAV 音频时就会直接显示字幕。",
    ),
    GuideFaqItem(
        question = "离线语音模型下载较慢或网络不稳定怎么处理？",
        answer = "下载支持断点续传与镜像回退；你也可以在「本地语音识别模型」页展开「模型下载代理」填写本地 HTTP 代理，或在电脑端下载开源模型文件（tokens.txt + .onnx）后拷进手机，使用「从本地导入」直接导入。",
    ),
    GuideFaqItem(
        question = "AI 翻译提示 401 / 404 / 429 怎么排查？",
        answer = "可在「AI 翻译接口」页点击「测试连通性」快速定位：401 表示 API Key 无效或未开启权限；404 表示 Base URL 路径有误；429 表示触发限流或余额不足，建议把并发翻译数调低至 2–3 后重试（重试会自动复用已缓存音频）。",
    ),
    GuideFaqItem(
        question = "清理音频缓存会删掉我翻译好的双语字幕吗？",
        answer = "绝不会。WebDAV 临时音频缓存与已生成的精翻双语字幕完全分开存放，无论自动淘汰还是手动清理缓存，都不会影响已保存的字幕与离线语音模型。",
    ),
)

@Composable
fun AppGuideScreen(
    hasAudioSource: Boolean,
    audioSourceSummary: String,
    hasModelReady: Boolean,
    modelSummary: String,
    hasAiKey: Boolean,
    aiSummary: String,
    onJumpSection: (String) -> Unit,
    onReplayOnboarding: () -> Unit,
    onBack: () -> Unit,
) {
    val readyCount = listOf(hasAudioSource, hasModelReady, hasAiKey).count { it }
    val expandedFaq = remember { mutableStateMapOf<Int, Boolean>() }

    SettingsSubPageScaffold(title = "使用指引", onBack = onBack) { padding ->
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // 1. 实时配置就绪清单
            item(key = "guide-checklist") {
                SettingsGroupHeader(
                    title = "快速上手清单（$readyCount / 3 已就绪）",
                )
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (readyCount == 3) {
                                "全部基础配置已就绪，现在可以自由导入、播放并一键生成双语字幕了！"
                            } else {
                                "按顺序完成下面 3 步即可开启完整双语字幕体验（点击任意一项直达配置页）："
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LinearProgressIndicator(
                            progress = { (readyCount / 3f).coerceIn(0.06f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                    }

                    SettingsGroupDivider(indent = 14.dp)

                    GuideChecklistRow(
                        done = hasAudioSource,
                        title = "1. 导入音频来源（本地 / WebDAV）",
                        subtitle = audioSourceSummary,
                        actionLabel = if (hasAudioSource) "管理" else "去添加",
                        onClick = { onJumpSection("local") },
                    )
                    SettingsGroupDivider(indent = 48.dp)
                    GuideChecklistRow(
                        done = hasModelReady,
                        title = "2. 准备离线语音识别模型",
                        subtitle = modelSummary,
                        actionLabel = if (hasModelReady) "查看" else "去下载",
                        onClick = { onJumpSection("model") },
                    )
                    SettingsGroupDivider(indent = 48.dp)
                    GuideChecklistRow(
                        done = hasAiKey,
                        title = "3. 填写 AI 翻译 API Key",
                        subtitle = aiSummary,
                        actionLabel = if (hasAiKey) "调整" else "去填写",
                        onClick = { onJumpSection("ai") },
                    )
                }
            }

            // 2. 四步完整教程
            item(key = "guide-steps-header") {
                SettingsGroupHeader("4 步上手流程")
            }

            GUIDE_STEPS.forEach { step ->
                item(key = "step-${step.number}") {
                    SettingsGroupCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = step.number,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Text(
                                    text = step.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = step.icon,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Text(
                                text = step.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = step.tips,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
            }

            // 3. 常见问题 FAQ
            item(key = "guide-faq") {
                SettingsGroupHeader("常见问题（FAQ）")
                SettingsGroupCard {
                    GUIDE_FAQS.forEachIndexed { idx, faq ->
                        val isExpanded = expandedFaq[idx] == true
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expandedFaq[idx] = !isExpanded }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = faq.question,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = if (isExpanded) "收起" else "展开",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            AnimatedVisibility(visible = isExpanded) {
                                Text(
                                    text = faq.answer,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                        }
                        if (idx < GUIDE_FAQS.lastIndex) {
                            SettingsGroupDivider(indent = 14.dp)
                        }
                    }
                }
            }

            // 4. 快捷操作：重播首次引导 & 前往 WebDAV
            item(key = "guide-actions") {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { onJumpSection("webdav") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Default.Cloud, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("配置 WebDAV", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onReplayOnboarding,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("重播欢迎引导", maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideChecklistRow(
    done: Boolean,
    title: String,
    subtitle: String,
    actionLabel: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = if (done) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
            contentDescription = if (done) "已完成" else "待配置",
            tint = if (done) GUIDE_GREEN else GUIDE_AMBER,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = actionLabel,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(18.dp),
        )
    }
}
