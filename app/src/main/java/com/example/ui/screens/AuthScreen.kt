package com.example.ui.screens

import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.data.model.ServerConfig
import com.example.ui.DigitalViewModel
import com.example.ui.components.E2eePill
import com.example.ui.components.ServerStatusBanner
import com.example.ui.theme.AppLanguage
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.launch

private enum class AuthTab { LOGIN, REGISTER, VERIFY, RESET }

@Composable
fun AuthScreen(
    vm: DigitalViewModel,
    serverUrl: String,
    reachable: Boolean?,
    wsConnected: Boolean,
    serverConfig: ServerConfig,
    isArabic: Boolean,
    busy: Boolean,
    onOpenServerConfig: () -> Unit,
    onAuthenticated: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(AuthTab.LOGIN) }

    var displayName by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var otpCode by remember { mutableStateOf("") }
    var twoStepPin by remember { mutableStateOf("") }
    var needsTwoStep by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(16f / 8f)) {
            Image(
                painter = painterResource(R.drawable.img_welcome_hero),
                contentDescription = if (isArabic) "شعار منصة ديجيتال" else "Digital Platform Hero",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
            ) {
                E2eePill(isArabic = isArabic)
                Spacer(Modifier.height(6.dp))
                Text(
                    if (isArabic) "ديجيتال" else "Digital",
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    if (isArabic) "مراسلة مستقلة مشفّرة عبر خادمك الخاص — بدون أرقام هاتف"
                    else "Independent E2EE messaging on your own server — no phone numbers",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f),
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        ServerStatusBanner(
            serverUrl = serverUrl,
            reachable = reachable,
            wsConnected = wsConnected,
            isArabic = isArabic,
            onConfigureClick = onOpenServerConfig,
            onRetryClick = { vm.checkServerConfig() },
        )

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (tab) {
                            AuthTab.LOGIN -> if (isArabic) "تسجيل الدخول" else "Sign In"
                            AuthTab.REGISTER -> if (isArabic) "إنشاء حساب جديد" else "Create Account"
                            AuthTab.VERIFY -> if (isArabic) "تأكيد البريد (Brevo)" else "Verify Email (Brevo)"
                            AuthTab.RESET -> if (isArabic) "استعادة كلمة المرور" else "Reset Password"
                        },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    TextButton(
                        onClick = { vm.setLanguage(if (isArabic) AppLanguage.EN else AppLanguage.AR) },
                        modifier = Modifier.testTag("auth_language_toggle"),
                    ) {
                        Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isArabic) "EN" else "عربي")
                    }
                }

                if (tab == AuthTab.LOGIN || tab == AuthTab.REGISTER) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = tab == AuthTab.LOGIN,
                            onClick = { tab = AuthTab.LOGIN },
                            shape = SegmentedButtonDefaults.itemShape(0, 2),
                            modifier = Modifier.testTag("auth_tab_login"),
                        ) { Text(if (isArabic) "دخول" else "Sign In") }
                        SegmentedButton(
                            selected = tab == AuthTab.REGISTER,
                            onClick = { tab = AuthTab.REGISTER },
                            shape = SegmentedButtonDefaults.itemShape(1, 2),
                            modifier = Modifier.testTag("auth_tab_register"),
                        ) { Text(if (isArabic) "حساب جديد" else "Register") }
                    }
                }

                if (tab == AuthTab.REGISTER) {
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        label = { Text(if (isArabic) "الاسم المعروض" else "Display name") },
                        leadingIcon = { Icon(Icons.Outlined.Person, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("register_name_input"),
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text(if (isArabic) "اسم المستخدم (اختياري)" else "Username (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("register_username_input"),
                    )
                }

                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text(if (isArabic) "البريد الإلكتروني" else "Email address") },
                    leadingIcon = { Icon(Icons.Outlined.AlternateEmail, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("auth_email_input"),
                )

                if (tab == AuthTab.LOGIN || tab == AuthTab.REGISTER || tab == AuthTab.RESET) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = {
                            Text(
                                if (tab == AuthTab.RESET) (if (isArabic) "كلمة المرور الجديدة" else "New password")
                                else (if (isArabic) "كلمة المرور (8 أحرف على الأقل)" else "Password (min 8 chars)"),
                            )
                        },
                        leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("auth_password_input"),
                    )
                }

                if (needsTwoStep && tab == AuthTab.LOGIN) {
                    OutlinedTextField(
                        value = twoStepPin,
                        onValueChange = { twoStepPin = it },
                        label = { Text(if (isArabic) "رمز التحقق بخطوتين" else "Two-step PIN") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("auth_two_step_input"),
                    )
                }

                if (tab == AuthTab.VERIFY || tab == AuthTab.RESET) {
                    OutlinedTextField(
                        value = otpCode,
                        onValueChange = { otpCode = it },
                        label = { Text(if (isArabic) "رمز التحقق المرسل عبر Brevo" else "OTP code from Brevo email") },
                        leadingIcon = { Icon(Icons.Outlined.MarkEmailRead, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("auth_otp_input"),
                    )
                }

                Button(
                    onClick = {
                        when (tab) {
                            AuthTab.LOGIN -> vm.loginWithEmail(
                                email = email,
                                password = password,
                                twoStepPin = twoStepPin.takeIf { it.isNotBlank() },
                                onNeedsTwoStep = { needsTwoStep = true },
                                onSuccess = onAuthenticated,
                            )
                            AuthTab.REGISTER -> vm.registerWithEmail(
                                name = displayName,
                                email = email,
                                password = password,
                                username = username.takeIf { it.isNotBlank() },
                                onResult = { ok, _ -> if (ok) tab = AuthTab.VERIFY },
                            )
                            AuthTab.VERIFY -> vm.verifyEmailOtp(email, otpCode, onSuccess = onAuthenticated)
                            AuthTab.RESET -> vm.resetPassword(email, otpCode, password) { ok -> if (ok) tab = AuthTab.LOGIN }
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("auth_submit_button"),
                ) {
                    if (busy) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Text(
                            when (tab) {
                                AuthTab.LOGIN -> if (isArabic) "دخول" else "Sign In"
                                AuthTab.REGISTER -> if (isArabic) "إنشاء الحساب وإرسال رمز Brevo" else "Register & send Brevo code"
                                AuthTab.VERIFY -> if (isArabic) "تأكيد وتفعيل الحساب" else "Verify & activate"
                                AuthTab.RESET -> if (isArabic) "حفظ كلمة المرور الجديدة" else "Reset password"
                            },
                        )
                    }
                }

                if (tab == AuthTab.LOGIN) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(
                            onClick = { tab = AuthTab.RESET },
                            modifier = Modifier.testTag("auth_forgot_button"),
                        ) {
                            Text(if (isArabic) "نسيت كلمة المرور؟" else "Forgot password?")
                        }
                        TextButton(
                            onClick = { tab = AuthTab.VERIFY },
                            modifier = Modifier.testTag("auth_have_code_button"),
                        ) {
                            Text(if (isArabic) "لدي رمز تأكيد" else "Have OTP code?")
                        }
                    }
                } else if (tab == AuthTab.RESET) {
                    TextButton(
                        onClick = { vm.requestPasswordReset(email) {} },
                        modifier = Modifier.testTag("auth_send_reset_otp"),
                    ) {
                        Text(if (isArabic) "إرسال رمز الاستعادة إلى البريد" else "Send reset OTP to email")
                    }
                    TextButton(onClick = { tab = AuthTab.LOGIN }) {
                        Text(if (isArabic) "العودة للدخول" else "Back to Sign In")
                    }
                } else if (tab == AuthTab.VERIFY) {
                    TextButton(onClick = { tab = AuthTab.LOGIN }) {
                        Text(if (isArabic) "العودة للدخول" else "Back to Sign In")
                    }
                }

                HorizontalDivider()

                // Native Android Google OAuth via Credential Manager (server-verified, ZERO Firebase)
                OutlinedButton(
                    onClick = {
                        val clientId = serverConfig.googleClientId
                        if (clientId.isNullOrBlank()) {
                            vm.showInfo(
                                if (isArabic) "اضبط GOOGLE_CLIENT_ID على خادم Node.js لتفعيل الدخول بحساب Google الأصلي."
                                else "Configure GOOGLE_CLIENT_ID on the Node.js server to enable native Google OAuth.",
                            )
                            return@OutlinedButton
                        }
                        val activity = context as? Activity ?: return@OutlinedButton
                        scope.launch {
                            try {
                                val option = GetSignInWithGoogleOption.Builder(clientId).build()
                                val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
                                val cred = CredentialManager.create(activity).getCredential(activity, request).credential
                                val idToken = GoogleIdTokenCredential.createFrom(cred.data).idToken
                                vm.loginWithGoogleIdToken(idToken, onSuccess = onAuthenticated)
                            } catch (_: NoCredentialException) {
                                vm.showInfo(
                                    if (isArabic) "لا يوجد حساب Google مسجّل على هذا الجهاز حاليًا."
                                    else "No Google account is available on this device.",
                                )
                            } catch (err: GetCredentialException) {
                                vm.showInfo(
                                    if (isArabic) "تعذر إكمال Google OAuth: ${err.localizedMessage ?: "أُلغي الطلب"}"
                                    else "Google OAuth cancelled or failed: ${err.localizedMessage}",
                                )
                            } catch (err: Throwable) {
                                vm.showInfo(
                                    if (isArabic) "تعذر التحقق عبر Google: ${err.localizedMessage ?: "خطأ غير متوقع"}"
                                    else "Google Sign-In error: ${err.localizedMessage}",
                                )
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("auth_google_button"),
                ) {
                    Text(
                        if (isArabic) "المتابعة باستخدام Google (OAuth الأصلي)"
                        else "Continue with Google (Native OAuth)",
                    )
                }

                Text(
                    if (isArabic) "لا يطلب تطبيق ديجيتال رقم هاتف أو رسائل SMS. جميع المفاتيح السرية (Google / Brevo) محفوظة على الخادم فقط."
                    else "Digital never uses phone numbers or SMS. All secrets (Google / Brevo) live strictly on the server.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
