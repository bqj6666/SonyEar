package io.github.bqj6666.sonyear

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
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * About tab with GPLv3 attribution to Mercury000/SonyPods and bqj6666/FxxkMoondrop.
 */
class AboutFragment : Fragment() {
    private val repoUrl = "https://github.com/bqj6666/SonyEar"

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val act = requireActivity()
        Lang.refresh(act)
        val pal = ThemeUtil.Palette(act)
        val page = M3Ui.largeHeaderPage(act, pal, Lang.t(act, "关于", "關於", "About"))
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(96))
        }

        val header = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
            val chip = FrameLayout(act).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(24).toFloat()
                    setColor(pal.container)
                }
                addView(ImageView(act).apply {
                    setImageResource(R.drawable.ic_headphones)
                    setColorFilter(pal.onContainer)
                }, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
            }
            addView(chip, LinearLayout.LayoutParams(dp(84), dp(84)).apply { bottomMargin = dp(14) })
            addView(TextView(act).apply {
                text = "SonyEar"
                textSize = 24f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(pal.onSurface)
            })
            addView(TextView(act).apply {
                text = verText()
                textSize = 13f
                setTextColor(pal.primary)
                setPadding(0, dp(4), 0, dp(4))
            })
            addView(TextView(act).apply {
                text = Lang.t(
                    act,
                    "面向 AOSP 的 Sony 蓝牙耳机助手 · Material 3 Expressive",
                    "面向 AOSP 的 Sony 藍牙耳機助手 · Material 3 Expressive",
                    "AOSP companion for Sony Bluetooth headphones · Material 3 Expressive",
                )
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(pal.onVariant)
            })
        }
        box.addView(M3Ui.wrapInCard(act, pal, header))

        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "项目", "專案", "Project")))
        val rowRepo = M3Ui.listRow(
            act, pal, R.drawable.ic_code,
            Lang.t(act, "源代码仓库", "原始碼倉庫", "Source repository"),
            repoUrl,
            null,
        ) { openUrl(repoUrl) }
        val rowUpdate = M3Ui.listRow(
            act, pal, R.drawable.ic_refresh,
            Lang.t(act, "检查更新", "檢查更新", "Check for updates"),
            Lang.t(act, "从 GitHub Releases 检查最新版本", "從 GitHub Releases 檢查最新版本", "Check latest GitHub release"),
            null,
        ) { checkUpdate() }
        box.addView(M3Ui.groupCard(act, pal, rowRepo, rowUpdate))

        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "开源与致谢", "開源與致謝", "Open Source & Credits")))
        val rowLicense = M3Ui.listRow(
            act, pal, R.drawable.ic_copyright,
            "GPLv3",
            Lang.t(
                act,
                "本项目以 GNU GPLv3 开源许可发布",
                "本專案以 GNU GPLv3 開源授權釋出",
                "Licensed under the GNU General Public License v3.0",
            ),
            null,
        ) { openUrl("https://www.gnu.org/licenses/gpl-3.0.html") }
        val rowSonyPods = M3Ui.listRow(
            act, pal, R.drawable.ic_headphones,
            "Mercury000 / SonyPods",
            Lang.t(
                act,
                "Sony Tandem v1/v2 协议引擎、能力探测与蓝牙通信层",
                "Sony Tandem v1/v2 協定引擎、能力探測與藍牙通訊層",
                "Sony Tandem v1/v2 protocol engine, capability probe & transport",
            ),
            null,
        ) { openUrl("https://github.com/Mercury000/SonyPods") }
        val rowFxxk = M3Ui.listRow(
            act, pal, R.drawable.ic_tune,
            "bqj6666 / FxxkMoondrop",
            Lang.t(
                act,
                "Material 3 Expressive 界面、App 进程架构与 AOSP Hook 基础",
                "Material 3 Expressive 介面、App 行程架構與 AOSP Hook 基礎",
                "Material 3 Expressive UI, app-process architecture & AOSP hook foundation",
            ),
            null,
        ) { openUrl("https://github.com/bqj6666/FxxkMoondrop") }
        box.addView(M3Ui.groupCard(act, pal, rowLicense, rowSonyPods, rowFxxk))

        page.sv.addView(box)
        return page.container
    }

    private fun checkUpdate() {
        val act = activity ?: return
        Toast.makeText(act, Lang.t(act, "正在检查更新…", "正在檢查更新…", "Checking for updates…"), Toast.LENGTH_SHORT).show()
        Thread {
            val res = runCatching { UpdateChecker.check(act, force = true) }.getOrNull()
            act.runOnUiThread {
                if (!isAdded) return@runOnUiThread
                val pal = ThemeUtil.Palette(act)
                when (res) {
                    is UpdateChecker.Result.Available -> {
                        val tag = res.info.tag
                        act.getSharedPreferences("cfg", 0).edit().putString("update_latest_tag", tag).apply()
                        M3Blur.showAlertDialog(
                            MaterialAlertDialogBuilder(act)
                                .setTitle(Lang.t(act, "发现新版本 $tag", "發現新版本 $tag", "New version $tag"))
                                .setMessage(res.info.notes.orEmpty())
                                .setNegativeButton(Lang.t(act, "稍后", "稍後", "Later"), null)
                                .setPositiveButton(Lang.t(act, "前往下载", "前往下載", "Download")) { _, _ ->
                                    openUrl(res.info.downloadUrl.ifBlank { "$repoUrl/releases/latest" })
                                },
                            pal,
                        )
                    }
                    is UpdateChecker.Result.UpToDate -> {
                        act.getSharedPreferences("cfg", 0).edit().remove("update_latest_tag").apply()
                        Toast.makeText(act, Lang.t(act, "已是最新版本", "已是最新版本", "Up to date"), Toast.LENGTH_SHORT).show()
                    }
                    is UpdateChecker.Result.Disabled -> {
                        openUrl("$repoUrl/releases/latest")
                    }
                    is UpdateChecker.Result.Failed, null -> {
                        Toast.makeText(act, Lang.t(act, "检查失败", "檢查失敗", "Check failed"), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }.start()
    }

    private fun verText(): String {
        val vn = runCatching {
            requireContext().packageManager.getPackageInfo(requireContext().packageName, 0).versionName
        }.getOrNull()
        return if (vn.isNullOrBlank()) "V1.0.0" else "V$vn"
    }

    private fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    private fun dp(v: Int): Int = Math.round(requireContext().resources.displayMetrics.density * v)
}
