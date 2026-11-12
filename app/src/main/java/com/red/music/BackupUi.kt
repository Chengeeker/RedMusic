package com.red.music

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun WebDavScreen() {
    val store = LocalMusic.current
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf(store.string("webdavUrl")) }
    var username by remember { mutableStateOf(store.string("webdavUsername")) }
    var directory by remember { mutableStateOf(store.string("webdavDirectory", "RedMusic")) }
    var password by remember {
        mutableStateOf(runCatching { store.secure.read("webdavPassword") }.getOrNull().orEmpty())
    }
    var busy by remember { mutableStateOf("") }
    val focus=androidx.compose.ui.platform.LocalFocusManager.current
    var result by remember {mutableStateOf<String?>(null)}
    var resultTitle by remember {mutableStateOf("连接测试结果")}
    var full by remember { mutableStateOf(false) }
    var confirmFull by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<JSONObject?>(null) }
    var fieldErrors by remember { mutableStateOf(emptyMap<String, String>()) }
    fun save(persist: Boolean): Boolean {
        val errors = mutableMapOf<String, String>()
        if (server.isBlank()) errors["server"] = "请输入 WebDAV 服务器地址"
        else runCatching { Backup.baseUrl(server) }.onFailure { errors["server"] = errorText(it) }
        if (username.isBlank()) errors["username"] = "请输入账号"
        if (password.isBlank()) errors["password"] = "请输入密码或授权 Token"
        fieldErrors = errors
        if (errors.isNotEmpty()) { result="请检查服务器地址、账号和密码";return false }
        Backup.baseUrl(server)
        Backup.directoryUrl(server, directory)
        if (username.isBlank() || password.isBlank()) throw MusicError("请输入账号和应用密码")
        if (!persist) return true
        store.set("webdavUrl", server.trim())
        store.set("webdavUsername", username)
        store.set("webdavDirectory", directory)
        store.secure.write("webdavPassword", password)
        return true
    }
    fun action(name: String, block: suspend () -> Unit) {
        if (busy.isNotEmpty()) return
        focus.clearFocus();result=null
        resultTitle=when(name){"test"->"连接测试结果";"upload"->"备份结果";else->"恢复结果"}
        busy = name
        scope.launch {
            try {
                if (!save(name!="restore")) return@launch
                block()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                run {result=webDavError(e)}
            } finally {
                busy = ""
            }
        }
    }
    fun upload() =
        action("upload") {
            Backup.upload(store, full)
            result = "备份已上传"
        }
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(top = LocalTopSpace.current)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            Modifier.fillMaxWidth()
                .background(colors.primaryContainer.copy(alpha = .4f), RoundedCornerShape(16.dp))
                .border(1.dp, colors.primary.copy(alpha = .2f), RoundedCornerShape(16.dp))
                .padding(15.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.CloudSync, null, tint = colors.primary)
            Column {
                Text(
                    "备份内容",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.primary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "备份应用设置、播放队列和最近播放，不包含封面或歌曲缓存。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        SectionCard {
            Column(Modifier.selectableGroup()) {
                listOf(false to "全量安全备份", true to "全量备份").forEach { (value, title) ->
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(
                                selected = full == value,
                                enabled = busy.isEmpty(),
                                role = Role.RadioButton,
                                onClick = musicClick { full = value },
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (value) "含登录凭据及 WebDAV 密码" else "不含登录凭据及 WebDAV 密码",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                            )
                            if (value)
                                Text(
                                    "含明文凭据，请妥善保管",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                )
                        }
                        RadioButton(
                            full == value,
                            null,
                            Modifier.size(24.dp),
                            enabled = busy.isEmpty(),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        SectionHeading("WebDAV 服务器配置")
        SectionCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OriginalDenseField(
                    server,
                    { server = it },
                    "服务器 URL",
                    Icons.Rounded.Link,
                    busy.isEmpty(),
                    hint = "例如: https://dav.jianguoyun.com/dav/",
                    error = fieldErrors["server"].orEmpty(),
                )
                OriginalDenseField(
                    username,
                    { username = it },
                    "账号 / 邮箱",
                    Icons.Rounded.PersonOutline,
                    busy.isEmpty(),
                    error = fieldErrors["username"].orEmpty(),
                )
                OriginalDenseField(
                    password,
                    { password = it },
                    "应用密码 / Token",
                    androidx.compose.material.icons.Icons.Outlined.Lock,
                    busy.isEmpty(),
                    secret = true,
                    error = fieldErrors["password"].orEmpty(),
                )
                OriginalDenseField(
                    directory,
                    { directory = it },
                    "备份文件夹名称",
                    androidx.compose.material.icons.Icons.Outlined.Folder,
                    busy.isEmpty(),
                    hint = "默认: RedMusic",
                )
                FeedbackOutlinedButton(
                    contentPadding =
                        PaddingValues(start = 16.dp, top = 8.dp, end = 24.dp, bottom = 8.dp),
                    enabled = busy.isEmpty(),
                    onClick = {
                        action("test") {
                            Backup.test(store)
                            result = "连接成功"
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) {
                    if (busy == "test")
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.WifiTethering, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (busy == "test") "正在测试连接..." else "测试服务器连接")
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        SectionHeading("云端备份与还原操作")
        SectionCard {
            Row(
                Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FeedbackButton(
                    enabled = busy.isEmpty(),
                    onClick = { if (full) confirmFull = true else upload() },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    if (busy == "upload")
                        CircularProgressIndicator(
                            Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = LocalContentColor.current,
                        )
                    else Icon(Icons.Rounded.CloudUpload, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (busy == "upload") "正在上传..." else "立即备份到云端")
                }
                FeedbackFilledTonalButton(
                    enabled = busy.isEmpty(),
                    onClick = { action("restore") { pendingRestore = Backup.download(store,server,username,password,directory) } },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    if (busy == "restore")
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.CloudDownload, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (busy == "restore") "正在拉取..." else "从云端恢复备份")
                }
            }
        }
    }
    if(busy.isEmpty()) result?.let { message ->
        AlertDialog(onDismissRequest={result=null},title={Text(resultTitle)},
            text={Text(message,Modifier.verticalScroll(rememberScrollState()))},
            confirmButton={FeedbackTextButton(onClick={result=null}){Text("知道了")}})
    }
    if (confirmFull)
        ConfirmDialog(
            "备份包含登录凭据",
            "全量备份为明文 JSON，持有者可能取得账号访问权限。仅保存到你信任的位置。",
            { confirmFull = false },
        ) {
            confirmFull = false
            upload()
        }
    pendingRestore?.let { data ->
        ConfirmDialog(
            "恢复备份？",
            if (data.str("backup_mode") == "full") "将恢复设置和队列；登录凭据通过验证后才替换当前会话。密钥不可用时先保留并校验原密文，保留密文不等于恢复旧资料。"
            else "将停止播放并覆盖备份中的设置和队列，保留当前账号。",
            { pendingRestore = null },
        ) {
            pendingRestore = null
            action("restore") {
                result = Backup.restore(store, data)
                server=store.string("webdavUrl");username=store.string("webdavUsername");directory=store.string("webdavDirectory","RedMusic")
                password=store.secure.read("webdavPassword").orEmpty()
            }
        }
    }
}
