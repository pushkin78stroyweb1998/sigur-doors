package ru.lst.doors

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import ru.lst.doors.oif.SocketTransport
import ru.lst.doors.ui.DoorsApp

class MainActivity : ComponentActivity() {
    private val store by lazy {
        DoorsStore(
            makeTransport = { SocketTransport() },
            storage = PrefsSettings(applicationContext),
            secrets = KeystoreSecrets(applicationContext),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { DoorsApp(store) }
    }
}
