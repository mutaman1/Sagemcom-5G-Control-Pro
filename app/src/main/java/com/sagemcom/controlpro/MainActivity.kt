package com.sagemcom.controlpro

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import com.sagemcom.controlpro.network.RouterApi
import com.sagemcom.controlpro.network.RouterProbe
import com.sagemcom.controlpro.network.RouterReadApi
import com.sagemcom.controlpro.network.RouterReadResult
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ControlProApp() }
    }
}

@androidx.compose.runtime.Composable
private fun ControlProApp() {
    val api = remember { RouterApi() }
    val scope = rememberCoroutineScope()
    val readApi = remember { RouterReadApi() }
    var readings by remember { mutableStateOf<List<RouterReadResult>>(emptyList()) }
    var reading by remember { mutableStateOf(false) }
    var probing by remember { mutableStateOf(false) }
    var probe by remember { mutableStateOf<RouterProbe?>(null) }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF55D6BE),
            secondary = Color(0xFF79A9FF),
            background = Color(0xFF0B1220),
            surface = Color(0xFF151F30)
        )
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        Text(
                            "Sagemcom",
                            color = Color(0xFF55D6BE),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "تحكم 5G Pro",
                            color = Color.White,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text("لوحة إدارة الراوتر", color = Color(0xFF9EACC2))
                    }
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(24.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF18283A))
                        ) {
                            Column(Modifier.padding(20.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    androidx.compose.material3.Icon(
                                        Icons.Default.Router,
                                        contentDescription = null,
                                        tint = Color(0xFF55D6BE)
                                    )
                                    Text(
                                        "  Sagemcom F@st 5866T",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Spacer(Modifier.height(12.dp))
                                Text("عنوان الراوتر: 192.168.1.1", color = Color(0xFFB8C6D9))
                                Spacer(Modifier.height(14.dp))
                                when {
                                    probing -> Row(verticalAlignment = Alignment.CenterVertically) {
                                        CircularProgressIndicator()
                                        Text("  جارٍ فحص الاتصال...", color = Color.White)
                                    }
                                    probe != null -> Text(
                                        probe!!.message + (probe!!.httpCode?.let { " (HTTP $it)" } ?: ""),
                                        color = if (probe!!.reachable) Color(0xFF55D6BE) else Color(0xFFFF9B9B)
                                    )
                                    else -> Text("لم يتم فحص الاتصال بعد", color = Color(0xFFB8C6D9))
                                }
                                Spacer(Modifier.height(16.dp))
                                Button(
                                    onClick = {
                                        scope.launch {
                                            probing = true
                                            probe = api.probe()
                                            probing = false
                                        }
                                    },
                                    enabled = !probing,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("فحص الاتصال بالراوتر")
                                }
                            }
                        }
                    }
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF151F30))
                        ) {
                            Column(Modifier.padding(18.dp)) {
                                Text("قراءة بيانات الراوتر", color = Color.White, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "قراءة فقط: الإشارة، نوع الشبكة، حالة الشريحة، الجلسة والأجهزة. لا يتم تغيير أي إعداد.",
                                    color = Color(0xFF9EACC2),
                                    fontSize = 13.sp
                                )
                                Spacer(Modifier.height(12.dp))
                                Button(
                                    onClick = {
                                        scope.launch {
                                            reading = true
                                            readings = readApi.readDashboard()
                                            reading = false
                                        }
                                    },
                                    enabled = !reading,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (reading) CircularProgressIndicator()
                                    else Text("قراءة المعلومات الآن")
                                }
                                readings.forEach { result ->
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        result.endpoint + " • " +
                                            (result.httpCode?.let { "HTTP $it" } ?: (result.error ?: "تعذر الاتصال")),
                                        color = if (result.httpCode == 200) Color(0xFF55D6BE) else Color(0xFFFFB36B),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    result.body?.let {
                                        Text(it.take(1800), color = Color(0xFFB8C6D9), fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                    item { FeatureCard(Icons.Default.NetworkCheck, "حالة الشبكة", "قراءة الإشارة والترددات بعد ربط واجهات الراوتر") }
                    item { FeatureCard(Icons.Default.Devices, "الأجهزة المتصلة", "عرض الأجهزة وإدارة الوصول بعد التحقق من API") }
                    item { FeatureCard(Icons.Default.Settings, "إعدادات متقدمة", "الترددات ودمج الحوامل وDNS — ستُفعّل بعد الاختبار") }
                    item {
                        Text(
                            "الإصدار 1.0.0 • نسخة تأسيسية",
                            color = Color(0xFF718198),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun FeatureCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF151F30))
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.material3.Icon(
                icon,
                contentDescription = null,
                tint = Color(0xFF55D6BE)
            )
            Column(Modifier.padding(start = 14.dp)) {
                Text(title, color = Color.White, fontWeight = FontWeight.Bold)
                Text(description, color = Color(0xFF9EACC2), fontSize = 13.sp)
            }
        }
    }
}
