package com.emilioeh.dinnerpicker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlin.random.Random

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                DinnerPickerApp()
            }
        }
    }
}

fun pickNextDinner(dinners: List<String>, lastPicked: String?, random: Random = Random.Default): String? {
    if (dinners.isEmpty()) return null
    if (dinners.size == 1) return dinners[0]
    val candidates = dinners.filter { it != lastPicked }.ifEmpty { dinners }
    return candidates[random.nextInt(candidates.size)]
}

@Composable
fun DinnerPickerApp() {
    var draft by remember { mutableStateOf("") }
    val dinners = remember { mutableStateListOf<String>() }
    var picked by remember { mutableStateOf<String?>(null) }

    fun addDinner() {
        val clean = draft.trim()
        if (clean.isEmpty()) return
        dinners.add(clean)
        draft = ""
    }

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Dinner Picker", style = MaterialTheme.typography.headlineMedium)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("Add a dinner") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { addDinner() }),
                )
                Button(onClick = { addDinner() }) {
                    Text("Add")
                }
            }

            Button(
                onClick = { picked = pickNextDinner(dinners, picked) },
                enabled = dinners.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Pick a dinner")
            }

            picked?.let { choice ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Tonight's pick", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(choice, style = MaterialTheme.typography.headlineSmall)
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(dinners) { dinner ->
                    Text(dinner, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}
