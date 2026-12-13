package ink.tooru.bicobico.content

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import ink.tooru.bicobico.data.Account
import ink.tooru.bicobico.platform.VerifyActivity
import kotlinx.coroutines.*

@Composable
internal fun SmsLogin(account: Account, cancel: () -> Unit) {
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var ticket by remember { mutableStateOf("") }
    var remaining by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("验证通过后，哔哩哔哩会向此号码发送短信") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    LaunchedEffect(remaining) { if (remaining > 0) { delay(1000); remaining-- } }
    fun submit(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block() } catch (e: Exception) { message = e.readable() }
            finally { busy = false }
        }
    }
    Column(Modifier.width(560.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)) {
        Text("手机验证码登录", fontSize = 26.sp, color = primary)
        TextField(value = phone, onValueChange = {
            val next = it.filter { digit -> digit in '0'..'9' }.take(11)
            if (next != phone) { phone = next; ticket = ""; code = "" }
        }, modifier = Modifier.fillMaxWidth(), enabled = !busy, placeholder = { Text("+86  中国大陆手机号") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(value = code, onValueChange = { code = it.filter { c -> c in '0'..'9' }.take(6) },
                modifier = Modifier.weight(1f), enabled = !busy, placeholder = { Text("短信验证码") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            Action(if (remaining > 0) "${remaining} 秒后重发" else "获取验证码",
                enabled = !busy && remaining == 0 && phone.matches(Regex("1[3-9][0-9]{9}"))) {
                submit {
                    message = "请完成安全验证"
                    val proof = VerifyActivity.verify(context, account.challenge())
                    ticket = account.sms(phone,proof)
                    remaining = 60
                    message = "验证码已发送，请在本机输入"
                }
            }
        }
        Text(message, color = secondary, fontSize = 17.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Action("取消", onClick = cancel)
            Action("登录", true, !busy && ticket.isNotBlank() && code.length == 6) {
                submit { account.login(phone,code,ticket) }
            }
        }
    }
}
