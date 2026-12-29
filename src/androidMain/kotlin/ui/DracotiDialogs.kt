package ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import network.DracotiSession
import ui.theme.ErrorColor
import ui.theme.HeaderBg
import ui.theme.OnPrimary
import ui.theme.OnSurface
import ui.theme.OnSurfaceVariant
import ui.theme.OutlineVariant
import ui.theme.Primary

// Android counterparts of the Dracoti dialogs in desktop's App.kt. The "?" opens on tap here (there
// is no hover), and Dracoti's login page is shown in a WebView instead of a separate browser window.

@Composable
private fun HelpToggle(expanded: Boolean, onToggle: () -> Unit) {
    IconButton(onClick = onToggle, modifier = Modifier.size(32.dp)) {
        Icon(Icons.Default.HelpOutline, "What does this do?",
            tint = if (expanded) Primary else OnSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun DracotiButton(label: String, help: String, primary: Boolean = false, onClick: () -> Unit) {
    var showHelp by remember { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (primary) {
                Button(
                    onClick = onClick,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(4.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Primary, contentColor = OnPrimary),
                ) { Text(label, fontSize = 12.sp) }
            } else {
                OutlinedButton(
                    onClick = onClick,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(1.dp, OutlineVariant),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = OnSurfaceVariant),
                ) { Text(label, fontSize = 12.sp) }
            }
            HelpToggle(showHelp) { showHelp = !showHelp }
        }
        if (showHelp) Text(help, fontSize = 12.sp, color = OnSurfaceVariant)
    }
}

// Shown before a search that includes Dracoti while signed out (see SearchViewModel.withDracotiPrompt).
@Composable
fun DracotiPromptDialog(vm: SearchViewModel) {
    ModalScrim {
        DialogSurface {
            Text(
                if (vm.dracotiSessionExpired) DracotiText.PROMPT_TITLE_EXPIRED else DracotiText.PROMPT_TITLE,
                fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Primary,
            )
            Text(DracotiText.PROMPT_BODY, fontSize = 13.sp, color = OnSurface)
            Text(DracotiText.PROMPT_QUESTION, fontSize = 13.sp, color = OnSurface)
            Column {
                DracotiButton(DracotiText.SIGN_IN, DracotiText.SIGN_IN_HELP, primary = true) { vm.showDracotiSignIn() }
                DracotiButton(DracotiText.NOT_NOW, DracotiText.NOT_NOW_HELP) { vm.skipDracotiSignIn() }
                DracotiButton(DracotiText.REMOVE, DracotiText.REMOVE_HELP) { vm.removeDracoti() }
                DracotiButton(DracotiText.DONT_ASK, DracotiText.DONT_ASK_HELP) { vm.suppressDracotiSignIn() }
            }
        }
    }
}

@Composable
fun DracotiSignInDialog(vm: SearchViewModel) {
    if (vm.dracotiLoginOpen) {
        DracotiLoginPage(
            onSignedIn = vm::onDracotiLoginSucceeded,
            onClose = { vm.onDracotiLoginFailed(DracotiText.WINDOW_CLOSED) },
        )
        return
    }
    var showAccountHelp by remember { mutableStateOf(false) }
    BackHandler { vm.leaveDracotiSignIn() }
    ModalScrim {
        DialogSurface {
            Text(DracotiText.SIGN_IN_TITLE, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Primary)
            Text(DracotiText.SIGN_IN_BODY, fontSize = 13.sp, color = OnSurface)
            Text(DracotiText.SIGN_IN_TIP, fontSize = 12.sp, color = OnSurfaceVariant)
            vm.dracotiLoginError?.let { Text(it, fontSize = 12.sp, color = ErrorColor) }
            DracotiButton(DracotiText.OPEN_LOGIN, DracotiText.OPEN_LOGIN_HELP, primary = true) { vm.openDracotiLogin() }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(DracotiText.NO_ACCOUNT, fontSize = 12.sp, color = OnSurfaceVariant)
                Text(DracotiText.CREATE_ACCOUNT, fontSize = 12.sp, color = Primary, textDecoration = TextDecoration.Underline,
                    modifier = Modifier.clickable { vm.createDracotiAccount() }.padding(vertical = 8.dp))
                HelpToggle(showAccountHelp) { showAccountHelp = !showAccountHelp }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { vm.leaveDracotiSignIn() }) {
                    Text(DracotiText.BACK, fontSize = 12.sp, color = OnSurfaceVariant)
                }
            }
            if (showAccountHelp) Text(DracotiText.CREATE_ACCOUNT_HELP, fontSize = 12.sp, color = OnSurfaceVariant)
        }
    }
}

private fun webViewSessionCookie(): Pair<String, String>? =
    CookieManager.getInstance().getCookie(DracotiSession.ACCOUNT_URL).orEmpty().split(";")
        .map { it.trim().substringBefore('=') to it.trim().substringAfter('=', "") }
        .firstOrNull { (name, value) -> DracotiSession.isSessionCookie(name, value) }

// The WebView's cookie store outlives the page. Cleared before signing in, so a lapsed session isn't
// mistaken for a new one, and after, so DracotiSession holds the only copy.
private fun clearWebViewSession() {
    webViewSessionCookie()?.let { (name, _) ->
        CookieManager.getInstance().setCookie(DracotiSession.ACCOUNT_URL, "$name=; Max-Age=0; Path=/; Secure")
    }
}

@SuppressLint("SetJavaScriptEnabled") // Dracoti's human check needs JavaScript and DOM storage.
@Composable
private fun DracotiLoginPage(onSignedIn: (String, String) -> Unit, onClose: () -> Unit) {
    BackHandler { onClose() }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            val (name, value) = webViewSessionCookie() ?: continue
            clearWebViewSession()
            onSignedIn(name, value)
            break
        }
    }
    Column(
        Modifier.fillMaxSize().background(HeaderBg).statusBarsPadding().navigationBarsPadding().imePadding(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 16.dp)) {
            Text(DracotiSession.HOST, fontSize = 13.sp, color = OnSurface, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close", tint = OnSurfaceVariant) }
        }
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { context ->
                clearWebViewSession()
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = WebViewClient() // keeps navigation inside this view
                    loadUrl(DracotiSession.ACCOUNT_URL)
                }
            },
            onRelease = { it.destroy() },
        )
    }
}

/** Says why Dracoti is missing from the plans when its prices were hidden; nothing otherwise. */
@Composable
fun DracotiOrderWarning(vm: SearchViewModel) {
    val hidden by remember { derivedStateOf { vm.dracotiListingsWithoutPrice } }
    if (hidden == 0) return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .padding(bottom = 10.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(Primary.copy(alpha = 0.08f))
            .border(1.dp, Primary.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Icon(Icons.Default.Warning, null, tint = Primary, modifier = Modifier.size(16.dp))
        Text(DracotiText.orderWarning(hidden, vm.dracotiSignedIn), fontSize = 12.sp, color = OnSurface, modifier = Modifier.weight(1f))
        if (!vm.dracotiSignedIn) {
            Text(DracotiText.SIGN_IN, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Primary,
                modifier = Modifier.clickable { vm.showDracotiSignIn() }.padding(vertical = 6.dp))
        }
    }
}
