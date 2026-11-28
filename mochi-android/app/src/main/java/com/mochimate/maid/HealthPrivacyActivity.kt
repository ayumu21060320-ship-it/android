package com.mochimate.maid

import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView

/** Health Connect の許可画面から開かれる「健康データの使いかた」(Google の決まりで必要) */
class HealthPrivacyActivity : MochiActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        setContentView(ScrollView(this).apply {
            addView(TextView(this@HealthPrivacyActivity).apply {
                textSize = 15f
                setTextColor(getColor(R.color.ink))
                setLineSpacing(0f, 1.3f)
                val p = (20 * d).toInt()
                setPadding(p, p, p, p)
                text = """
                    もちもちメイドは、Health Connect から次のデータを「読む」だけです。書きこんだり、消したりはしません。

                    ・体重 … 体重のグラフと、メイドさんの声かけに使います
                    ・歩数 … ホームの「歩数」と、メイドさんの声かけに使います

                    読んだデータはこのスマホの中だけに保存し、インターネットには送りません。ほかの人やほかの会社に渡すこともありません。

                    つなぐのをやめたい時は、Health Connect の設定で「もちもちメイド」の許可を外してください。
                """.trimIndent()
            })
        })
    }
}
