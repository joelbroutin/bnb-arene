package fr.joelbroutin.arene

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import fr.joelbroutin.arene.ui.AreneTheme
import fr.joelbroutin.arene.ui.Racine

class MainActivity : ComponentActivity() {
    private val vm: AreneViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AreneTheme { Racine(vm) } }
    }

    override fun onStart() {
        super.onStart()
        vm.reprendre()
    }

    override fun onStop() {
        vm.pause()
        super.onStop()
    }
}
