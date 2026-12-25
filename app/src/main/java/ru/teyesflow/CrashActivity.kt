package ru.teyesflow
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
class CrashActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this); root.orientation = LinearLayout.VERTICAL; root.setPadding(28,28,28,28)
        val title = TextView(this); title.text = "TEYES FLOW завершился с ошибкой. Выбери действие:"; title.textSize = 16f
        val tv = TextView(this); tv.text = intent.getStringExtra("trace") ?: "no trace"; tv.textSize = 11f
        val sv = ScrollView(this); sv.addView(tv)
        val b1 = Button(this); b1.text = "Настройки приложения (удалить / сброс)"
        b1.setOnClickListener { try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {} }
        val b2 = Button(this); b2.text = "Вернуть штатный лаунчер Teyes"
        b2.setOnClickListener {
            val t = try { packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).firstOrNull { it.activityInfo.packageName != packageName }?.activityInfo?.packageName } catch (e: Exception) { null }
            if (t != null) { try { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(t).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {} }
            else { try { startActivity(Intent("android.settings.HOME_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {} }
            finish()
        }
        val b3 = Button(this); b3.text = "Выбор лаунчера по умолчанию"
        b3.setOnClickListener { try { startActivity(Intent("android.settings.HOME_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {} }
        root.addView(title); root.addView(sv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)); root.addView(b1); root.addView(b2); root.addView(b3)
        setContentView(root)
    }
}
