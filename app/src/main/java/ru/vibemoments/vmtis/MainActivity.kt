package ru.vibemoments.vmtis

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable

private data class StoreTab(val title: String, val icon: String)

private val tabs = listOf(
    StoreTab("Главная", "⌂"),
    StoreTab("Другие", "＋"),
    StoreTab("Обновления", "↓"),
    StoreTab("Другое", "⋯"),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { StoreApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StoreApp() {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    MaterialTheme {
        Scaffold(
            topBar = { TopAppBar(title = { Text(tabs[selected].title) }) },
            bottomBar = {
                NavigationBar {
                    tabs.forEachIndexed { index, tab ->
                        NavigationBarItem(
                            selected = selected == index,
                            onClick = { selected = index },
                            icon = { Text(tab.icon) },
                            label = { Text(tab.title) },
                        )
                    }
                }
            },
        ) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("VMT Insider Store", style = MaterialTheme.typography.headlineSmall)
                Text(
                    when (selected) {
                        0 -> "Официальные приложения VMT"
                        1 -> "Добавляйте Android-источники по HTTPS-ссылке на JSON-фид"
                        2 -> "Проверяйте доступные обновления"
                        else -> "Настройки и сведения о программе"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (selected == 0) {
                    Text("Каталог подключается…", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
