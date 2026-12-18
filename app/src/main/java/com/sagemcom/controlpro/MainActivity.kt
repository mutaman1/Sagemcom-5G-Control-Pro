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
import androidx.compose.ui.graphics.Brush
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
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

private val Bg = Color(0xFF07111F)
private val Panel = Color(0xFF111F32)
private val Panel2 = Color(0xFF172A40)
private val Accent = Color(0xFF55E0C2)
private val Blue = Color(0xFF6DA9FF)
private val Muted = Color(0xFF9AABC1)

private fun prettyJson(raw: String): String = runCatching {
    when (val value = JSONTokener(raw).nextValue()) {
        is JSONObject -> value.toString(2)
        is JSONArray -> value.toString(2)
        else -> raw
    }
}.getOrDefault(raw)

private fun findAuthFlag(value: Any?): Boolean? = when (value) {
    is JSONObject -> {
        val keys = listOf("authenticated", "is_authenticated", "isAuthenticated", "logged_in", "loggedIn")
        val direct = keys.firstNotNullOfOrNull { key ->
            if (!value.has(key) || value.isNull(key)) null else when (val v = value.opt(key)) {
                is Boolean -> v
                is Number -> v.toInt() != 0
                is String -> when (v.lowercase()) {
                    "true", "1", "yes", "authenticated" -> true
                    "false", "0", "no", "unauthenticated" -> false
                    else -> null
                }
                else -> null
            }
        }
        direct ?: value.keys().asSequence().mapNotNull { key -> findAuthFlag(value.opt(key)) }.firstOrNull()
    }
    is JSONArray -> (0 until value.length()).asSequence().mapNotNull { findAuthFlag(value.opt(it)) }.firstOrNull()
    else -> null
}

private fun authenticationMessage(result: RouterReadResult?): String {
    if (result == null) return "لم تصل استجابة التحقق"
    val flag = result.body?.let { runCatching { findAuthFlag(JSONTokener(it).nextValue()) }.getOrNull() }
    return when (flag) {
        true -> "تم تأكيد المصادقة من الراوتر"
        false -> "الراوتر لا يؤكد وجود جلسة مصادقة"
        null -> "نتيجة المصادقة غير حاسمة • HTTP ${result.httpCode ?: "—"}"
    }
}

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
    var loginName by remember { mutableStateOf("admin") }
    var loginPassword by remember { mutableStateOf("") }
    var loginBusy by remember { mutableStateOf(false) }
    var loginResult by remember { mutableStateOf<RouterReadResult?>(null) }
    var authStatus by remember { mutableStateOf("لم يتم التحقق من الجلسة") }
    var dnsReading by remember { mutableStateOf(false) }
    var dnsReadings by remember { mutableStateOf<List<RouterReadResult>>(emptyList()) }

    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, secondary = Blue, background = Bg, surface = Panel)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Scaffold(
                containerColor = Bg,
                bottomBar = {
                    NavigationBar(containerColor = Color(0xFF0D1A2B), contentColor = Color.White) {
                        NavItem("الرئيسية", Icons.Default.Router, page == "home") { page = "home" }
                        NavItem("الشبكة", Icons.Default.NetworkCheck, page == "network") { page = "network" }
                        NavItem("الأجهزة", Icons.Default.Devices, page == "devices") { page = "devices" }
                        NavItem("DNS", Icons.Default.NetworkCheck, page == "dns") { page = "dns" }
                        NavItem("الإعدادات", Icons.Default.Settings, page == "settings") { page = "settings" }
                    }
                }
            ) { padding ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                    Header(page)
                    when (page) {
                        "home" -> HomePage(
                            probe = probe, probing = probing,
                            onProbe = { scope.launch { probing = true; probe = api.probe(); probing = false } },
                            onOpen = { page = it },
                            username = loginName,
                            password = loginPassword,
                            onUsernameChange = { loginName = it },
                            onPasswordChange = { loginPassword = it },
                            loginBusy = loginBusy,
                            loginResult = loginResult,
                            authStatus = authStatus,
                            onLogin = {
                                scope.launch {
                                    loginBusy = true
                                    loginResult = readApi.login(loginName, loginPassword)
                                    if (loginResult?.httpCode in 200..299) {
                                        authStatus = "جارٍ التحقق من جلسة الراوتر…"
                                        val auth = readApi.checkAuthentication()
                                        val check = auth.firstOrNull()
                                        authStatus = authenticationMessage(check)"
                                    } else {
                                        authStatus = loginResult?.error ?: "تعذر تسجيل الدخول"
                                    }
                                    loginBusy = false
                                }
                            }
                        )
                        "network" -> DataPage(
                            title = "الشبكة والإشارة",
                            subtitle = "قراءة بيانات 4G و5G وWi-Fi وحالة WAN من واجهات الراوتر. يلزم تسجيل الدخول قبل قراءة البيانات المحمية.",
                            reading = reading, readings = readings.filter { it.endpoint.contains("cellular") || it.endpoint.contains("wireless") || it.endpoint.contains("/wan/") || it.endpoint.contains("/lan/") || it.endpoint.contains("network_parameters") },
                            onRead = { scope.launch { reading = true; readings = readApi.readDashboard(); reading = false } }
                        )
                        "dns" -> DataPage(
                            title = "إعدادات DNS",
                            subtitle = "قراءة إعدادات DNS العامة وIPv4 وIPv6 من الراوتر. هذه الصفحة للعرض فقط حالياً؛ تعديل الخوادم يحتاج تأكيد صيغة الكتابة وصلاحيات الحساب.",
                            reading = dnsReading, readings = dnsReadings,
                            onRead = { scope.launch { dnsReading = true; dnsReadings = readApi.readDns(); dnsReading = false } }
                        )
                        "devices" -> DataPage(
                            title = "الأجهزة المتصلة",
                            subtitle = "قراءة الأجهزة من قوائم Hosts وARP وDHCP. الحظر يتطلب جلسة مصادقة وصلاحية إدارة مؤكدة.",
                            reading = reading, readings = readings.filter { it.endpoint.contains("hosts") || it.endpoint.contains("dhcp") },
                            onRead = { scope.launch { reading = true; readings = readApi.readDashboard(); reading = false } }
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
        selected = selected, onClick = onClick,
        icon = { Icon(icon, contentDescription = label) },
        label = { Text(label, fontSize = 11.sp, fontWeight = FontWeight.Medium) },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = Accent, selectedTextColor = Accent,
            indicatorColor = Color(0xFF1B3B4A), unselectedIconColor = Muted, unselectedTextColor = Muted
        )
    )
}

@Composable
private fun Header(page: String) {
    val title = when (page) {
        "network" -> "الشبكة والإشارة"
        "devices" -> "إدارة الأجهزة"
        "dns" -> "إعدادات DNS"
        "settings" -> "الإعدادات"
        else -> "SAGEMCOM CONTROL PRO"
    }
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF0D1A2B)).padding(horizontal = 20.dp, vertical = 17.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(shape = RoundedCornerShape(13.dp), color = Color(0xFF17394A), modifier = Modifier.size(42.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Router, contentDescription = "Router", tint = Accent, modifier = Modifier.size(25.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.5.sp)
            Text("F@st 5866T  •  لوحة تحكم محلية", color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun HomePage(
    probe: RouterProbe?, probing: Boolean, onProbe: () -> Unit, onOpen: (String) -> Unit,
    username: String, password: String, onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit, loginBusy: Boolean,
    loginResult: RouterReadResult?, authStatus: String, onLogin: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = Panel),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(Modifier.background(Brush.linearGradient(listOf(Color(0xFF173B4A), Color(0xFF13243A), Panel)))) {
                    Column(Modifier.padding(21.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(color = Color(0xFF245B58), shape = RoundedCornerShape(50)) {
                                Text("ROUTER MANAGER", color = Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                            }
                            Spacer(Modifier.weight(1f))
                            Icon(Icons.Default.Router, contentDescription = null, tint = Accent, modifier = Modifier.size(31.dp))
                        }
                        Spacer(Modifier.height(18.dp))
                        Text("تحكّم بشبكتك", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
                        Text("إدارة راوتر Sagemcom من هاتفك", color = Color(0xFFB9C9D9), fontSize = 13.sp)
                        Spacer(Modifier.height(18.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("عنوان الراوتر", color = Muted, fontSize = 11.sp)
                                Text("192.168.1.1", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("حالة الجلسة", color = Muted, fontSize = 11.sp)
                                Text(authStatus.take(46), color = if (authStatus == "تم تأكيد المصادقة من الراوتر") Accent else Color(0xFFFFC477), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.height(17.dp))
                        Button(
                            onClick = onProbe, enabled = !probing,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color(0xFF06201E)),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            if (probing) CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 2.dp, color = Color(0xFF06201E))
                            else Text("فحص اتصال الراوتر", fontWeight = FontWeight.Bold)
                        }
                        probe?.let {
                            Spacer(Modifier.height(9.dp))
                            Text(
                                it.message + (it.httpCode?.let { code -> "  •  HTTP $code" } ?: ""),
                                color = if (it.reachable) Accent else Color(0xFFFFA0A0),
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("تسجيل الدخول إلى الراوتر", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("أدخل اسم المستخدم وكلمة مرور لوحة الراوتر المحلية.", color = Muted, fontSize = 11.sp)
                    OutlinedTextField(value = username, onValueChange = onUsernameChange, modifier = Modifier.fillMaxWidth(), label = { Text("اسم المستخدم") }, singleLine = true)
                    OutlinedTextField(value = password, onValueChange = onPasswordChange, modifier = Modifier.fillMaxWidth(), label = { Text("كلمة المرور") }, singleLine = true)
                    Button(onClick = onLogin, enabled = !loginBusy && username.isNotBlank() && password.isNotEmpty(), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(13.dp)) {
                        if (loginBusy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("تسجيل الدخول")
                    }
                    loginResult?.let { result ->
                        Text(result.error ?: "HTTP " + (result.httpCode ?: "—") + " • " + (result.body ?: "تم إرسال الطلب"), color = if (result.httpCode in 200..299) Accent else Color(0xFFFFB0A8), fontSize = 11.sp)
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("لوحة التحكم", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text("الأقسام الرئيسية", color = Muted, fontSize = 11.sp)
            }
        }
        item {
            FeatureTile(Icons.Default.NetworkCheck, "الشبكة والإشارة", "معلومات اتصال 4G و5G وقوة الإشارة", "عرض البيانات") { onOpen("network") }
        }
        item {
            FeatureTile(Icons.Default.Devices, "الأجهزة المتصلة", "عرض الأجهزة الموجودة في شبكة الراوتر", "عرض الأجهزة") { onOpen("devices") }
        }
        item {
            FeatureTile(Icons.Default.NetworkCheck, "إعدادات DNS", "قراءة إعدادات DNS لـ IPv4 وIPv6", "عرض DNS") { onOpen("dns") }
        }
        item {
            FeatureTile(Icons.Default.Settings, "إعدادات التطبيق", "عنوان الراوتر ومعلومات الاتصال", "فتح الإعدادات") { onOpen("settings") }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel2), shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.NetworkCheck, contentDescription = null, tint = Blue)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("التحكم المتقدم", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("قفل الترددات ودمجها وحظر الأجهزة ستظهر كأوامر فعلية بعد تثبيت المصادقة وصلاحيات API، ولن تُعرض كأزرار وهمية.", color = Muted, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureTile(icon: ImageVector, title: String, description: String, action: String, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(19.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Row(Modifier.padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF1A3548), modifier = Modifier.size(49.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = title, tint = Accent, modifier = Modifier.size(25.dp))
                }
            }
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(description, color = Muted, fontSize = 11.sp)
                Spacer(Modifier.height(5.dp))
                Text(action, color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Text("‹", color = Accent, fontSize = 27.sp)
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
                    Spacer(Modifier.height(7.dp))
                    Text(subtitle, color = Muted, fontSize = 12.sp)
                    Spacer(Modifier.height(14.dp))
                    Button(onClick = onRead, enabled = !reading, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(13.dp)) {
                        if (reading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("تحديث البيانات")
                    }
                }
            }
        }
        if (readings.isEmpty()) item {
            Text("اضغط تحديث البيانات لطلب المعلومات من الراوتر.", color = Muted, modifier = Modifier.padding(8.dp))
        }
        items(readings.size) { index ->
            val result = readings[index]
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(result.endpoint, color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(result.httpCode?.let { "HTTP $it" } ?: (result.error ?: "لا توجد استجابة"), color = Color.White, fontSize = 13.sp)
                    result.body?.let { Text(prettyJson(it).take(5000), color = Muted, fontSize = 10.sp) }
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
                Text("http://192.168.1.1", color = Muted, fontSize = 13.sp)
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("الخصوصية والأمان", color = Color.White, fontWeight = FontWeight.Bold)
                Text("لا تُحفظ كلمة مرور الراوتر في المشروع أو GitHub. تُنفذ أوامر الإدارة بعد المصادقة والتحقق من الصلاحيات فقط.", color = Muted, fontSize = 12.sp)
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("الجهاز المستهدف", color = Color.White, fontWeight = FontWeight.Bold)
                Text("Sagemcom F@st 5866T  •  Firmware SGJy100058", color = Muted, fontSize = 12.sp)
            }
        }
    }
}
