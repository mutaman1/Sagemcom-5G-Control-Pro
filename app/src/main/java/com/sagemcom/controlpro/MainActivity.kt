package com.sagemcom.controlpro

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sagemcom.controlpro.network.RouterApi
import com.sagemcom.controlpro.network.RouterProbe
import com.sagemcom.controlpro.network.RouterReadApi
import com.sagemcom.controlpro.network.RouterReadResult
import kotlinx.coroutines.launch

private val Bg = Color(0xFF09111F)
private val Panel = Color(0xFF142238)
private val Accent = Color(0xFF55D6BE)
private val Muted = Color(0xFF9EACC2)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ControlProApp() }
    }
}

@Composable
private fun ControlProApp() {
    var page by remember { mutableStateOf("home") }
    val api = remember { RouterApi() }
    val readApi = remember { RouterReadApi() }
    val scope = rememberCoroutineScope()
    var probing by remember { mutableStateOf(false) }
    var probe by remember { mutableStateOf<RouterProbe?>(null) }
    var reading by remember { mutableStateOf(false) }
    var readings by remember { mutableStateOf<List<RouterReadResult>>(emptyList()) }

    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, secondary = Color(0xFF79A9FF), background = Bg, surface = Panel)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Scaffold(
                containerColor = Bg,
                bottomBar = {
                    NavigationBar(containerColor = Color(0xFF101C2D), contentColor = Color.White) {
                        NavItem("الرئيسية", Icons.Default.Router, page == "home") { page = "home" }
                        NavItem("الشبكة", Icons.Default.NetworkCheck, page == "network") { page = "network" }
                        NavItem("الأجهزة", Icons.Default.Devices, page == "devices") { page = "devices" }
                        NavItem("الإعدادات", Icons.Default.Settings, page == "settings") { page = "settings" }
                    }
                }
            ) { padding ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                    Header(page) { page = "home" }
                    when (page) {
                        "home" -> HomePage(
                            probe = probe, probing = probing,
                            onProbe = {
                                scope.launch { probing = true; probe = api.probe(); probing = false }
                            },
                            onOpen = { page = it }
                        )
                        "network" -> DataPage(
                            title = "الشبكة والإشارة",
                            subtitle = "قراءة بيانات 4G و5G من واجهات الراوتر. أوامر التغيير غير مفعّلة قبل التحقق منها.",
                            reading = reading, readings = readings,
                            onRead = { scope.launch { reading = true; readings = readApi.readDashboard().filter { it.endpoint.contains("cellular") }; reading = false } }
                        )
                        "devices" -> DataPage(
                            title = "الأجهزة المتصلة",
                            subtitle = "قراءة قائمة الأجهزة من الراوتر. الحظر وإدارة الوصول ستضاف بعد التحقق من صلاحيات API.",
                            reading = reading, readings = readings.filter { it.endpoint.contains("hosts") },
                            onRead = { scope.launch { reading = true; readings = readApi.readDashboard().filter { it.endpoint.contains("hosts") }; reading = false } }
                        )
                        else -> SettingsPage()
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.NavItem(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = { Icon(icon, contentDescription = label) },
        label = { Text(label, fontSize = 11.sp) },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = Accent, selectedTextColor = Accent,
            indicatorColor = Color(0xFF203A4A), unselectedIconColor = Muted, unselectedTextColor = Muted
        )
    )
}

@Composable
private fun Header(page: String, onBack: () -> Unit) {
    val title = when(page) { "network" -> "الشبكة والإشارة"; "devices" -> "الأجهزة المتصلة"; "settings" -> "الإعدادات"; else -> "Sagemcom Control Pro" }
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF101C2D)).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Router, contentDescription = "شعار الراوتر", tint = Accent, modifier = Modifier.size(30.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("F@st 5866T • لوحة تحكم محلية", color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun HomePage(
    probe: RouterProbe?, probing: Boolean, onProbe: () -> Unit, onOpen: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp)) {
                    Text("مرحباً بك", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("تحكم براوترك من مكان واحد", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text("192.168.1.1  •  Sagemcom F@st 5866T", color = Muted, fontSize = 12.sp)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onProbe, enabled = !probing, modifier = Modifier.fillMaxWidth()) {
                        if (probing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Text("فحص اتصال الراوتر")
                    }
                    probe?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it.message + (it.httpCode?.let { code -> " (HTTP $code)" } ?: ""), color = if(it.reachable) Accent else Color(0xFFFFA0A0))
                    }
                }
            }
        }
        item { Text("أقسام التحكم", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
        item { FeatureTile(Icons.Default.NetworkCheck, "الشبكة والإشارة", "حالة 4G و5G وقوة الإشارة", "فتح تفاصيل الشبكة") { onOpen("network") } }
        item { FeatureTile(Icons.Default.Devices, "الأجهزة المتصلة", "عرض الأجهزة التي يتعرف عليها الراوتر", "فتح قائمة الأجهزة") { onOpen("devices") } }
        item { FeatureTile(Icons.Default.Settings, "الإعدادات", "إعدادات التطبيق والاتصال", "فتح الإعدادات") { onOpen("settings") } }
        item { Text("ملاحظة: التغييرات الحساسة مثل قفل الترددات والحظر لن تُفعّل قبل التأكد من أوامر الراوتر.", color = Muted, fontSize = 12.sp) }
    }
}

@Composable
private fun FeatureTile(icon: ImageVector, title: String, description: String, action: String, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF203A4A), modifier = Modifier.size(52.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = title, tint = Accent, modifier = Modifier.size(27.dp)) }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(description, color = Muted, fontSize = 12.sp)
                Spacer(Modifier.height(5.dp))
                Text(action, color = Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
            Text("‹", color = Accent, fontSize = 28.sp)
        }
    }
}

@Composable
private fun DataPage(title: String, subtitle: String, reading: Boolean, readings: List<RouterReadResult>, onRead: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(18.dp)) {
                    Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(subtitle, color = Muted, fontSize = 13.sp)
                    Spacer(Modifier.height(14.dp))
                    Button(onClick = onRead, enabled = !reading, modifier = Modifier.fillMaxWidth()) {
                        if (reading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("تحديث البيانات")
                    }
                }
            }
        }
        if (readings.isEmpty()) item { Text("اضغط تحديث البيانات لقراءة المعلومات من الراوتر.", color = Muted, modifier = Modifier.padding(8.dp)) }
        items(readings.size) { index ->
            val result = readings[index]
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(result.endpoint, color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(result.httpCode?.let { "HTTP $it" } ?: (result.error ?: "لا توجد استجابة"), color = Color.White, fontSize = 13.sp)
                    result.body?.let { Text(it.take(2500), color = Muted, fontSize = 11.sp) }
                }
            }
        }
    }
}

@Composable
private fun SettingsPage() {
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("إعدادات التطبيق", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("عنوان الراوتر", color = Color.White, fontWeight = FontWeight.Bold)
                Text("192.168.1.1", color = Muted, fontSize = 13.sp)
            }
        }\n        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("حالة التطوير", color = Color.White, fontWeight = FontWeight.Bold)
                Text("القراءة من واجهات API قيد الاختبار. لا يتم تخزين كلمة المرور أو عرضها.", color = Muted, fontSize = 13.sp)
            }
        }
    }
}
