package com.novavpn.app

import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SubscriptionScheduler.schedule(this)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFA77BFF),
                    onPrimary = Color(0xFF170C2B),
                    secondary = Color(0xFF6DDBD0),
                    background = Color(0xFF090613),
                    surface = Color(0xFF171126),
                    onSurface = Color(0xFFF7F1FF)
                )
            ) {
                NovaHomeScreen(this)
            }
        }
    }
}

@Composable
private fun NovaHomeScreen(activity: MainActivity) {
    val scope = rememberCoroutineScope()
    val vpnState by VpnStatus.state.collectAsState()
    var snapshot by remember { mutableStateOf(SubscriptionRepository.loadCached(activity)) }
    var loading by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("Готово к подключению") }
    var pendingConfig by remember { mutableStateOf<String?>(null) }

    val vpnPermission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val config = pendingConfig
        pendingConfig = null
        if (result.resultCode == android.app.Activity.RESULT_OK && !config.isNullOrBlank()) {
            AutoVlessVpnService.start(activity, config, "nova-auto")
            statusText = "Автоматический сервер запускается"
        } else if (!config.isNullOrBlank()) {
            statusText = "Разрешение VPN не выдано"
        }
    }

    LaunchedEffect(Unit) {
        if (snapshot.nodes.isEmpty()) {
            loading = true
            statusText = "Первичная загрузка источников…"
            runCatching {
                SubscriptionRepository.refresh(activity)
            }.onSuccess {
                snapshot = it
                statusText = if (it.nodes.isEmpty()) "Серверы пока не найдены" else "Найдено серверов: ${it.nodes.size}"
            }.onFailure {
                statusText = "Не удалось загрузить подписки"
            }
            loading = false
        }
    }

    val connected = vpnState == VpnConnectionState.CONNECTED ||
        vpnState == VpnConnectionState.CONNECTING

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF1A1030), Color(0xFF0D0918), Color(0xFF07050E))
                )
            )
            .padding(20.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("NOVA VPN", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black, color = Color.White)
                    Text("SMART CONNECTION", style = MaterialTheme.typography.labelSmall, color = Color(0xFFB8A4DE))
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(Color(0xFF332052), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text("✦", color = Color(0xFFD8C6FF), style = MaterialTheme.typography.headlineSmall)
                }
            }

            Spacer(Modifier.height(6.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1A1428))
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(104.dp)
                            .background(
                                if (connected) Color(0xFF17483F) else Color(0xFF30204D),
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (connected) "✓" else "N",
                            style = MaterialTheme.typography.displayMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (connected) Color(0xFF75E3CB) else Color(0xFFC8A9FF)
                        )
                    }

                    Text(
                        when (vpnState) {
                            VpnConnectionState.CONNECTED -> "ЗАЩИЩЁННОЕ ПОДКЛЮЧЕНИЕ"
                            VpnConnectionState.CONNECTING -> "ПОДКЛЮЧАЕМСЯ…"
                            VpnConnectionState.ERROR -> "ОШИБКА ПОДКЛЮЧЕНИЯ"
                            VpnConnectionState.DISCONNECTED -> "VPN ОТКЛЮЧЁН"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        if (connected) "sing-box выбирает быстрый доступный сервер и перепроверяет его каждую минуту"
                        else "Автоматически загрузим подписки, проверим узлы и выберем лучший доступный",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFB9AEC9),
                        textAlign = TextAlign.Center
                    )

                    Button(
                        onClick = {
                            if (connected) {
                                AutoVlessVpnService.stop(activity)
                                statusText = "Отключение…"
                            } else {
                                scope.launch {
                                    loading = true
                                    statusText = "Загружаем и проверяем подписки…"
                                    val refreshed = runCatching {
                                        SubscriptionRepository.refresh(activity)
                                    }.getOrElse {
                                        SubscriptionRepository.loadCached(activity)
                                    }
                                    snapshot = refreshed
                                    if (refreshed.nodes.isEmpty()) {
                                        statusText = "Нет доступных конфигураций. Проверь подключение к интернету."
                                        loading = false
                                        return@launch
                                    }
                                    val prepared = runCatching {
                                        AutoConfigBuilder.build(refreshed.nodes)
                                    }.getOrElse {
                                        statusText = it.message ?: "Не удалось собрать VPN-конфигурацию"
                                        loading = false
                                        return@launch
                                    }
                                    statusText = "Подготовлено узлов: ${prepared.testedNodes}. Запрашиваем разрешение VPN…"
                                    pendingConfig = prepared.json
                                    val permissionIntent = VpnService.prepare(activity)
                                    if (permissionIntent == null) {
                                        AutoVlessVpnService.start(activity, prepared.json, "nova-auto")
                                        pendingConfig = null
                                        statusText = "Автоматический сервер запускается"
                                    } else {
                                        vpnPermission.launch(permissionIntent)
                                    }
                                    loading = false
                                }
                            }
                        },
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth().height(58.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (connected) Color(0xFF543B70) else Color(0xFFA77BFF),
                            contentColor = Color.White
                        )
                    ) {
                        Text(
                            when {
                                loading -> "ПОДОЖДИТЕ…"
                                connected -> "ОТКЛЮЧИТЬ VPN"
                                else -> "ПОДКЛЮЧИТЬСЯ"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF171126))
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("АВТОВЫБОР СЕРВЕРА", color = Color(0xFFCFB7FF), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Найдено конфигураций", color = Color(0xFFB9AEC9))
                        Text(snapshot.nodes.size.toString(), color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Источников подписок", color = Color(0xFFB9AEC9))
                        Text(SubscriptionRepository.sources.size.toString(), color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Обновление", color = Color(0xFFB9AEC9))
                        Text(
                            snapshot.updatedAt.takeIf { it > 0L }?.let {
                                SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(it))
                            } ?: "ещё не было",
                            color = Color.White,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                loading = true
                                statusText = "Обновляем все источники…"
                                val result = runCatching { SubscriptionRepository.refresh(activity) }
                                result.onSuccess {
                                    snapshot = it
                                    val successful = it.reports.count { report -> report.count > 0 }
                                    statusText = "Найдено ${it.nodes.size}; источников с результатом: $successful из ${SubscriptionRepository.sources.size}"
                                }.onFailure {
                                    statusText = "Ошибка обновления: ${it.message ?: "сеть недоступна"}"
                                }
                                loading = false
                            }
                        },
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF33234C))
                    ) {
                        Text(if (loading) "ОБНОВЛЯЕМ…" else "ОБНОВИТЬ ПОДПИСКИ")
                    }
                    Text(statusText, color = Color(0xFFD2C7E4), style = MaterialTheme.typography.bodySmall)
                }
            }

            Text(
                "Подписки автоматически обновляются в фоне раз в час. Активная группа URL-test проверяет доступность через HTTPS и переключается при сбое узла.",
                color = Color(0xFF8F829F),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
