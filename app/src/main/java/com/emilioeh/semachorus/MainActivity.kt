package com.emilioeh.semachorus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.emilioeh.semachorus.ui.App

class MainActivity : ComponentActivity() {
    private val model: ChorusModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.emilioeh.semachorus.work.Endings.listen(this)
        enableEdgeToEdge()
        setContent { App(model) }
    }

    override fun onStart() { super.onStart(); model.cameBack() }
}
