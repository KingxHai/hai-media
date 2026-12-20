package nl.haidonovan.haimedia.download

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * DownloadManager meldt "klaar" (ook als de app niet open is): status bijwerken. Tik op een lopende
 * downloadmelding → Downloads. Doet verder niets met de inhoud van het intent (dus veilig als exported).
 */
class DownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            DownloadManager.ACTION_DOWNLOAD_COMPLETE -> runCatching { Downloads.refresh() }
            DownloadManager.ACTION_NOTIFICATION_CLICKED -> runCatching {
                context.startActivity(
                    Intent(context, nl.haidonovan.haimedia.MainActivity::class.java)
                        .putExtra(nl.haidonovan.haimedia.MainActivity.EXTRA_OPEN_DOWNLOADS, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
            }
        }
    }
}
