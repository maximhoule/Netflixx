package com.maxim.marquee.ui

import androidx.compose.foundation.layout.heightIn

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maxim.marquee.AppModel
import com.maxim.marquee.BrowseState
import com.maxim.marquee.PlayReq
import com.maxim.marquee.RowModel
import com.maxim.marquee.RowSource
import com.maxim.marquee.Screen
import com.maxim.marquee.data.Addon
import com.maxim.marquee.data.CardItem
import com.maxim.marquee.data.MetaItem
import com.maxim.marquee.data.Repo
import com.maxim.marquee.data.Store
import com.maxim.marquee.data.StreamItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- Emby sign-in

@Composable
fun EmbyLoginScreen(model: AppModel) {
    var address by remember { mutableStateOf(Store.embyServer ?: "") }
    var user by remember { mutableStateOf(Store.embyUserName ?: "") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val userFr = remember { FocusRequester() }
    // Start on the Connect button: focusing a text box pops the keyboard up over the screen.
    val connectFr = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; tryRequestFocus(connectFr) }

    fun submit() {
        if (busy) return
        if (user.isBlank()) { tryRequestFocus(userFr); return }
        busy = true; error = null
        model.embyLogin(address, user, password) { msg -> error = msg; busy = false }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White, unfocusedTextColor = Color.White,
        focusedBorderColor = Color.White, unfocusedBorderColor = Color(0xFF666666),
        focusedLabelColor = Color.White, unfocusedLabelColor = C.Dim, cursorColor = C.Red,
    )
    val setupUrl = rememberPhoneSetup(model)
    Column(
        Modifier.fillMaxSize().background(C.Bg).padding(horizontal = 64.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Connect Emby", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "Use your Emby Connect email and password (leave Server URL empty: your server is found for you), " +
                "or your server URL with your server username. Jellyfin servers work too.",
            color = C.Dim, fontSize = 15.sp, lineHeight = 21.sp,
        )
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(400.dp)) {
                OutlinedTextField(
                    value = user, onValueChange = { user = it }, singleLine = true,
                    label = { Text("Emby Connect email or username") }, colors = fieldColors,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(userFr),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password, onValueChange = { password = it }, singleLine = true,
                    label = { Text("Password") }, colors = fieldColors,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = address, onValueChange = { address = it }, singleLine = true,
                    label = { Text("Server URL (optional with Emby Connect)") }, colors = fieldColors,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.moveFocus(FocusDirection.Down) }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(14.dp))
                ActionButton(
                    if (busy) "Connecting…" else "Connect", modifier = Modifier.fillMaxWidth(), focusRequester = connectFr,
                    onClick = { submit() },
                )
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = C.Red, fontSize = 14.sp, lineHeight = 19.sp)
                }
            }
            Spacer(Modifier.width(56.dp))
            Text("or", color = C.Dim, fontSize = 20.sp)
            Spacer(Modifier.width(56.dp))
            PhoneSetupPanel(setupUrl, "Type it on your phone")
        }
    }
}

// ---------------------------------------------------------------- login

@Composable
fun LoginScreen(model: AppModel) {
    var email by remember { mutableStateOf(Store.email ?: "") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val emailFr = remember { FocusRequester() }
    // Start on the Sign in button, not the email box: focusing a text box pops the keyboard
    // up over half the screen (and over the QR code).
    val signInFr = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; tryRequestFocus(signInFr) }

    fun submit() {
        if (busy || email.isBlank() || password.isEmpty()) return
        busy = true; error = null
        model.login(email, password) { msg -> error = msg; busy = false }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White, unfocusedTextColor = Color.White,
        focusedBorderColor = Color.White, unfocusedBorderColor = Color(0xFF666666),
        focusedLabelColor = Color.White, unfocusedLabelColor = C.Dim, cursorColor = C.Red,
    )

    val setupUrl = rememberPhoneSetup(model)
    // TV screens are wide but short: title on top, then the form and the QR code side by side.
    Column(
        Modifier.fillMaxSize().background(C.Bg).padding(horizontal = 64.dp, vertical = 40.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("MARQUEE", color = C.Red, fontSize = 44.sp, fontWeight = FontWeight.Black, maxLines = 1)
        Spacer(Modifier.height(8.dp))
        Text(
            if (model.profiles.size > 1) "${Store.activeProfile.name}: sign in with a Stremio account" else "Sign in with your Stremio account",
            color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
        )
        Text(
            "Your addons (Duck Streams included), library, Continue Watching and progress load automatically.",
            color = C.Dim, fontSize = 16.sp, lineHeight = 22.sp,
        )
        Spacer(Modifier.height(28.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(400.dp)) {
                OutlinedTextField(
                    value = email, onValueChange = { email = it }, singleLine = true,
                    label = { Text("Stremio email") }, colors = fieldColors,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(emailFr),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = password, onValueChange = { password = it }, singleLine = true,
                    label = { Text("Password") }, colors = fieldColors,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.moveFocus(FocusDirection.Down) }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(18.dp))
                ActionButton(
                    if (busy) "Signing in…" else "Sign in", modifier = Modifier.fillMaxWidth(), focusRequester = signInFr,
                    onClick = { if (email.isBlank() || password.isEmpty()) tryRequestFocus(emailFr) else submit() },
                )
                if (model.profiles.size > 1) {
                    Spacer(Modifier.height(10.dp))
                    ActionButton("Switch profile", modifier = Modifier.fillMaxWidth(), onClick = { model.openProfiles() })
                }
                error?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, color = C.Red, fontSize = 15.sp)
                }
            }
            Spacer(Modifier.width(56.dp))
            Text("or", color = C.Dim, fontSize = 20.sp)
            Spacer(Modifier.width(56.dp))
            PhoneSetupPanel(setupUrl, "Sign in from your phone")
        }
    }
}
