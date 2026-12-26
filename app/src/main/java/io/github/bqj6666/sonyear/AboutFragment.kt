package io.github.bqj6666.sonyear

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.Fragment

/**
 * 关于页（对齐 FxxkMoondrop 的 Material 3 Expressive 布局与精简文案）。
 *
 * - 顶部品牌卡：ScallopView 形变波浪圆 + 应用图标 + 名称/副标题 + 版本/许可 chip + 快捷按钮
 * - 项目分组：更新日志、反馈问题、作者、致谢
 * - 许可分组：开源许可（GNU GPL v3.0）
 */
class AboutFragment : Fragment() {

    private val repoUrl = "https://github.com/bqj6666/SonyEar"

    private fun dp(v: Int): Int = Math.round(requireContext().resources.displayMetrics.density * v)

    private fun spacer(h: Int): View = View(requireContext()).apply {
        layoutParams = LinearLayout.LayoutParams(1, h)
    }

    /** 版本号：`V1.0.0`。唯一来源是 PackageManager，不硬编码。 */
    private fun verText(): String {
        val vn: String? = try {
            @Suppress("DEPRECATION")
            requireContext().packageManager
                .getPackageInfo(requireContext().packageName, 0).versionName
        } catch (_: Exception) {
            null
        }
        if (vn.isNullOrBlank()) return "V1.0.0"
        return "V" + vn.removePrefix("alpha")
    }

    private fun openUrl(url: String) {
        val act = activity ?: return
        try {
            act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
        }
    }

    /**
     * 更新日志：按本机版本 tag 精确拉取远端发布说明，拿不到时回退到 APK 内置
     * `assets/CHANGELOG.md` 中对应的 `## <versionName>` 段落。
     */
    private fun showChangelog() {
        val ctx = requireContext()
        val pal = ThemeUtil.Palette(ctx)
        val (dlg, body) = M3Ui.materialDialog(ctx, pal.primary, pal.card)

        body.addView(
            M3Ui.dialogTitle(ctx, Lang.t("更新日志", "更新日誌", "Changelog"), pal.onSurface),
            LinearLayout.LayoutParams(-1, -2)
        )

        val ver = TextView(ctx)
        ver.text = verText()
        ver.textSize = 14f
        ver.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        ver.setTextColor(pal.primary)
        ver.gravity = Gravity.CENTER_HORIZONTAL
        body.addView(ver, LinearLayout.LayoutParams(-1, -2))
        body.addView(spacer(dp(16)))

        val content = LinearLayout(ctx)
        content.orientation = LinearLayout.VERTICAL
        content.addView(
            M3Ui.loadingRow(
                ctx, pal,
                Lang.t("正在获取更新日志…", "正在取得更新日誌…", "Fetching the changelog…")
            ),
            LinearLayout.LayoutParams(-1, -2)
        )

        // 宽度 = 弹窗宽（0.84 屏宽，见 M3Ui.materialDialog）减去 body 左右各 24dp 内边距
        val availW = (resources.displayMetrics.widthPixels * 0.84f).toInt() - dp(48)
        val maxH = (resources.displayMetrics.heightPixels * 0.52f).toInt()

        val contentSv = ScrollView(ctx)
        contentSv.addView(content)
        body.addView(
            contentSv,
            LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT)
        )

        body.addView(spacer(dp(16)))
        val actions = LinearLayout(ctx)
        actions.orientation = LinearLayout.HORIZONTAL
        actions.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        actions.addView(
            M3Ui.textButton(ctx, pal, Lang.t("关闭", "關閉", "Close")) { dlg.dismiss() },
            LinearLayout.LayoutParams(-2, -2)
        )
        body.addView(actions, LinearLayout.LayoutParams(-1, -2))
        dlg.show()

        val tag = UpdateChecker.localStableTag(ctx)
        fetchReleaseBody(tag) { notes ->
            if (!isAdded || !dlg.isShowing) return@fetchReleaseBody
            // 远端拿不到就用 APK 内置的 CHANGELOG.md 兜底（离线也能看到本版说明）
            val text = notes?.takeIf { it.isNotBlank() } ?: localChangelogSection()
            renderChangelog(content, contentSv, text, availW, maxH, pal)
        }
    }

    /** 后台拉某个 tag 的发布说明，结果回主线程。 */
    private fun fetchReleaseBody(tag: String?, onDone: (String?) -> Unit) {
        val appCtx = requireContext().applicationContext
        Thread {
            val body = try {
                UpdateChecker.releaseBody(appCtx, tag)
            } catch (_: Throwable) {
                null
            }
            activity?.runOnUiThread { if (isAdded) onDone(body) }
        }.start()
    }

    /** 从 APK 内置的 assets/CHANGELOG.md 截出「本机版本」那一段。 */
    private fun localChangelogSection(): String? {
        return try {
            val ctx = context ?: return null
            val text = ctx.assets.open("CHANGELOG.md").bufferedReader().use { it.readText() }
            val name = try {
                @Suppress("DEPRECATION")
                ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
            } catch (_: Throwable) {
                null
            } ?: return null
            val idx = text.indexOf("## " + name)
            if (idx < 0) return null
            val rest = text.substring(idx)
            val next = rest.indexOf("\n## ", 4)
            (if (next > 0) rest.substring(0, next) else rest).trim().ifBlank { null }
        } catch (_: Throwable) {
            null
        }
    }

    /** 渲染本版更新日志并重算滚动高度。 */
    private fun renderChangelog(
        content: LinearLayout,
        sv: ScrollView,
        notes: String?,
        availW: Int,
        maxH: Int,
        pal: ThemeUtil.Palette
    ) {
        try {
            val ctx = context ?: return
            content.removeAllViews()

            val tv = TextView(ctx)
            tv.text = if (notes.isNullOrBlank()) {
                Lang.t(
                    "未找到当前版本的更新日志，可在 GitHub 仓库查看完整记录。",
                    "找不到目前版本的更新日誌，可在 GitHub 倉庫檢視完整紀錄。",
                    "No release notes for this build. See CHANGELOG.md on GitHub."
                )
            } else {
                prettyNotes(notes)
            }
            tv.textSize = 14f
            tv.setTextColor(pal.onVariant)
            tv.setLineSpacing(dp(2).toFloat(), 1.25f)
            content.addView(tv, LinearLayout.LayoutParams(-1, -2))

            // 与初次构建同一套测量方式，避免顺序不同造成高度跳变
            content.measure(
                View.MeasureSpec.makeMeasureSpec(availW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val lp = sv.layoutParams
            lp.height = if (content.measuredHeight > maxH) maxH
            else LinearLayout.LayoutParams.WRAP_CONTENT
            sv.layoutParams = lp
        } catch (_: Throwable) {
            // 弹窗里的渲染失败不打扰用户
        }
    }

    /** 后台检查更新（force=true 绕过缓存并始终允许手动触发），结果回主线程。 */
    private fun runCheckUpdate(force: Boolean, onResult: (UpdateChecker.Result) -> Unit) {
        val appCtx = requireContext().applicationContext
        Thread {
            val res = try {
                UpdateChecker.check(appCtx, force)
            } catch (_: Throwable) {
                UpdateChecker.Result.Failed
            }
            activity?.runOnUiThread { if (isAdded) onResult(res) }
        }.start()
    }

    /** 检查更新弹窗：强制重查并按 M3 规范展示更新说明与下载按钮。 */
    private fun checkUpdate() {
        val act = activity ?: return
        val pal = ThemeUtil.Palette(act)
        val (dlg, body) = M3Ui.materialDialog(act, pal.primary, pal.card)

        body.addView(
            M3Ui.dialogTitle(act, Lang.t("检查更新", "檢查更新", "Check for updates"), pal.onSurface),
            LinearLayout.LayoutParams(-1, -2)
        )
        body.addView(spacer(dp(10)))

        val loading = M3Ui.loadingRow(
            act, pal,
            Lang.t("正在检查…", "正在檢查…", "Checking…")
        )
        body.addView(loading, LinearLayout.LayoutParams(-1, -2))

        val msg = TextView(act)
        msg.textSize = 14f
        msg.setTextColor(pal.onVariant)
        msg.setLineSpacing(dp(2).toFloat(), 1.25f)
        msg.visibility = View.GONE
        body.addView(msg, LinearLayout.LayoutParams(-1, -2))

        val notesBox = LinearLayout(act)
        notesBox.orientation = LinearLayout.VERTICAL
        val availW = (resources.displayMetrics.widthPixels * 0.84f).toInt() - dp(48)
        val maxH = (resources.displayMetrics.heightPixels * 0.42f).toInt()
        val notesSv = ScrollView(act)
        notesSv.addView(notesBox)
        notesSv.visibility = View.GONE
        body.addView(
            notesSv,
            LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT)
        )

        body.addView(spacer(dp(16)))
        val actions = LinearLayout(act)
        actions.orientation = LinearLayout.HORIZONTAL
        actions.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        actions.addView(
            M3Ui.textButton(act, pal, Lang.t("关闭", "關閉", "Close")) { dlg.dismiss() },
            LinearLayout.LayoutParams(-2, -2)
        )
        body.addView(actions, LinearLayout.LayoutParams(-1, -2))
        dlg.show()

        runCheckUpdate(force = true) { res ->
            val a = activity ?: return@runCheckUpdate
            if (!isAdded || !dlg.isShowing) return@runCheckUpdate
            loading.visibility = View.GONE
            msg.visibility = View.VISIBLE
            val sp = a.applicationContext.getSharedPreferences("cfg", Context.MODE_PRIVATE)
            when (res) {
                is UpdateChecker.Result.Disabled -> {
                    msg.text = Lang.t(
                        "请先在设置中开启检查更新",
                        "請先在設定中開啟檢查更新",
                        "Enable update checks in Settings first"
                    )
                }
                is UpdateChecker.Result.UpToDate -> {
                    sp.edit()
                        .remove("update_latest_tag")
                        .remove("update_avail_tag")
                        .remove("update_avail_name")
                        .apply()
                    msg.text = Lang.t(
                        "已是最新版（${res.currentLabel}）",
                        "已是最新版（${res.currentLabel}）",
                        "Up to date (${res.currentLabel})"
                    )
                }
                is UpdateChecker.Result.Available -> {
                    val tag = res.info.tag
                    val label = res.info.versionName?.takeIf { it.isNotBlank() } ?: tag
                    sp.edit()
                        .putString("update_latest_tag", tag)
                        .putString("update_avail_tag", tag)
                        .putString("update_avail_name", label)
                        .apply()
                    val statusText = Lang.t(
                        "发现新版本 $label",
                        "發現新版本 $label",
                        "Update available: $label"
                    )
                    msg.text = statusText

                    val rawNotes = res.info.notes
                    val tv = TextView(a)
                    tv.text = if (rawNotes.isNullOrBlank()) {
                        Lang.t("暂无更新说明", "暫無更新說明", "No release notes.")
                    } else {
                        prettyNotes(rawNotes)
                    }
                    tv.textSize = 14f
                    tv.setTextColor(pal.onVariant)
                    tv.setLineSpacing(dp(2).toFloat(), 1.25f)
                    notesBox.addView(tv, LinearLayout.LayoutParams(-1, -2))
                    notesBox.measure(
                        View.MeasureSpec.makeMeasureSpec(availW, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                    )
                    notesSv.layoutParams = LinearLayout.LayoutParams(
                        -1,
                        if (notesBox.measuredHeight > maxH) maxH
                        else LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(12) }
                    notesSv.visibility = View.VISIBLE

                    val lp = LinearLayout.LayoutParams(-2, -2)
                    lp.marginStart = dp(8)
                    val dlUrl = res.info.downloadUrl.ifBlank { "$repoUrl/releases/latest" }
                    actions.addView(
                        M3Ui.filledButton(a, pal, Lang.t("下载", "下載", "Download")) {
                            openUrl(dlUrl)
                        },
                        lp
                    )
                }
                is UpdateChecker.Result.Failed -> {
                    msg.text = Lang.t(
                        "检查失败，请稍后重试",
                        "檢查失敗，請稍後重試",
                        "Check failed. Try again later."
                    )
                }
            }
        }
    }

    /** 把 release body / CHANGELOG markdown 粗加工成可读纯文本。 */
    private fun prettyNotes(raw: String): String {
        val out = ArrayList<String>()
        for (line in raw.split("\n")) {
            val t = line.trim().replace("**", "")
            when {
                t.isEmpty() -> if (out.isNotEmpty() && out.last().isNotEmpty()) out.add("")
                t.startsWith("> [!") -> Unit
                t == ">" -> Unit
                t.startsWith(">") -> out.add(t.removePrefix(">").trim())
                t.startsWith("####") -> out.add(t.removePrefix("####").trim())
                t.startsWith("###") -> out.add(t.removePrefix("###").trim())
                t.startsWith("##") -> out.add(t.removePrefix("##").trim())
                t.startsWith("#") -> out.add(t.removePrefix("#").trim())
                t.startsWith("- ") || t.startsWith("* ") -> out.add("· " + t.substring(2))
                else -> out.add(t)
            }
        }
        return out.joinToString("\n").trim()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        super.onCreateView(inflater, container, savedInstanceState)
        val act = requireActivity()
        Lang.refresh(act)
        val pal = ThemeUtil.Palette(act)

        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(M3Ui.pageBackgroundColor(act, pal))

        val page = M3Ui.largeHeaderPage(act, pal, Lang.t("关于", "關於", "About"))
        val sv = page.sv
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(16), dp(8), dp(16), dp(16))

        // ── 头部卡：居中应用图标 + 形变波浪圆 + 名称/副标题 + 版本/许可 chip + 快捷按钮 ──
        val header = LinearLayout(act)
        header.orientation = LinearLayout.VERTICAL
        header.gravity = Gravity.CENTER_HORIZONTAL
        header.setPadding(dp(24), dp(24), dp(24), dp(24))

        val iconWrap = FrameLayout(act)
        val iconColor = AppIconColor.of(act, pal.primary)
        val badge = ScallopView(
            act,
            (iconColor and 0x00FFFFFF) or 0x66000000,
            14000L,
            2400L
        )
        iconWrap.addView(badge, FrameLayout.LayoutParams(dp(136), dp(136), Gravity.CENTER))
        val iconView = ImageView(act)
        val loadedAppIcon = runCatching {
            act.packageManager.getApplicationIcon(act.packageName)
        }.getOrNull()
        if (loadedAppIcon != null) {
            iconView.setImageDrawable(loadedAppIcon)
            iconWrap.addView(iconView, FrameLayout.LayoutParams(dp(80), dp(80), Gravity.CENTER))
        } else {
            iconView.setImageResource(R.drawable.ic_headphones)
            iconView.setColorFilter(pal.onContainer)
            iconWrap.addView(iconView, FrameLayout.LayoutParams(dp(60), dp(60), Gravity.CENTER))
        }
        header.addView(iconWrap, LinearLayout.LayoutParams(dp(136), dp(136)))

        header.addView(spacer(dp(16)))
        val appTitle = TextView(act)
        appTitle.text = "SonyEar"
        appTitle.textSize = 28f
        appTitle.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        appTitle.setTextColor(pal.onSurface)
        header.addView(appTitle, LinearLayout.LayoutParams(-2, -2))

        header.addView(spacer(dp(6)))
        val tagline = TextView(act)
        tagline.text = Lang.t(
            "Sony 蓝牙耳机助手",
            "Sony 藍牙耳機助手",
            "Sony Bluetooth Headphones Assistant"
        )
        tagline.textSize = 14f
        tagline.setTextColor(pal.onVariant)
        tagline.gravity = Gravity.CENTER
        header.addView(tagline, LinearLayout.LayoutParams(-2, -2))

        header.addView(spacer(dp(14)))
        val chipRow = LinearLayout(act)
        chipRow.orientation = LinearLayout.HORIZONTAL
        chipRow.gravity = Gravity.CENTER
        fun infoChip(text: String): TextView {
            val tv = TextView(act)
            tv.text = text
            tv.textSize = 12f
            tv.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            tv.setTextColor(pal.onSurface)
            tv.gravity = Gravity.CENTER
            tv.setPadding(dp(14), dp(7), dp(14), dp(7))
            val cbg = GradientDrawable()
            cbg.cornerRadius = dp(16).toFloat()
            cbg.setColor(pal.surfaceContainerHigh)
            cbg.setStroke(M3Ui.hairline(act), pal.cardStroke)
            tv.background = cbg
            return tv
        }
        chipRow.addView(infoChip(verText()), LinearLayout.LayoutParams(-2, -2))
        val chipLicense = infoChip("GPL-3.0")
        val c2lp = LinearLayout.LayoutParams(-2, -2)
        c2lp.marginStart = dp(8)
        chipRow.addView(chipLicense, c2lp)
        header.addView(chipRow, LinearLayout.LayoutParams(-2, -2))

        header.addView(spacer(dp(16)))
        val btnRow = LinearLayout(act)
        btnRow.orientation = LinearLayout.HORIZONTAL
        btnRow.gravity = Gravity.CENTER
        val repoBtn = M3Ui.filledButton(
            act, pal, Lang.t("GitHub 仓库", "GitHub 倉庫", "Repository")
        ) { openUrl(repoUrl) }
        btnRow.addView(repoBtn, LinearLayout.LayoutParams(0, -2, 1f))
        if (UpdateChecker.isEnabled(act)) {
            val updBtn = M3Ui.tonalButton(
                act, pal, Lang.t("检测更新", "檢測更新", "Check updates")
            ) { checkUpdate() }
            val uLp = LinearLayout.LayoutParams(0, -2, 1f)
            uLp.marginStart = dp(8)
            btnRow.addView(updBtn, uLp)
        }
        header.addView(btnRow, LinearLayout.LayoutParams(-1, -2))
        box.addView(M3Ui.wrapInCard(act, pal, header), LinearLayout.LayoutParams(-1, -2))

        // ── 项目 ──
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t("项目", "專案", "Project")))
        val projRows = arrayOf(
            M3Ui.listRow(
                act, pal, R.drawable.ic_description,
                Lang.t("更新日志", "更新日誌", "Changelog"),
                null,
                M3Ui.chevron(act, pal.onVariant)
            ) { showChangelog() },
            M3Ui.listRow(
                act, pal, R.drawable.ic_bug_report,
                Lang.t("反馈问题", "回報問題", "Report an issue"),
                "GitHub Issues",
                M3Ui.chevron(act, pal.onVariant)
            ) { openUrl("$repoUrl/issues") },
            M3Ui.listRow(
                act, pal, R.drawable.ic_person,
                Lang.t("作者", "作者", "Author"),
                "bqj6666",
                null,
                null
            ),
            M3Ui.listRow(
                act, pal, R.drawable.ic_group,
                Lang.t("致谢", "致謝", "Credits"),
                "SonyPods · FxxkMoondrop",
                null,
                null
            ),
        )
        box.addView(
            M3Ui.groupCard(act, pal, *projRows),
            LinearLayout.LayoutParams(-1, -2)
        )

        // ── 许可 ──
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t("许可", "授權", "License")))
        box.addView(
            M3Ui.groupCard(
                act, pal,
                M3Ui.listRow(
                    act, pal, R.drawable.ic_copyright,
                    Lang.t("开源许可", "開源授權", "Open-source license"),
                    "GNU GPL v3.0",
                    M3Ui.chevron(act, pal.onVariant)
                ) { openUrl("$repoUrl/blob/main/LICENSE") }
            ),
            LinearLayout.LayoutParams(-1, -2)
        )

        sv.addView(box)
        root.addView(page.container, LinearLayout.LayoutParams(-1, 0, 1f))
        return root
    }
}
