package com.lzx21.schedule.ui.importer

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lzx21.schedule.core.R
import com.lzx21.schedule.domain.login.LoginCredentials
import com.lzx21.schedule.domain.login.LoginInputRules

@Composable
internal fun RememberSchoolLoginDialog(busy: Boolean, error: Boolean, onSave: (LoginCredentials) -> Unit, onDismiss: () -> Unit) {
    var account by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var password by remember { mutableStateOf(TextFieldValue()) }
    val valid = LoginInputRules.validate(account.text.trim(), password.text) == null
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.browser_login_title)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.browser_login_remember))
            OutlinedTextField(account, { account = it }, label = { Text(stringResource(R.string.browser_login_account)) },
                singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text(stringResource(R.string.browser_login_password)) },
                singleLine = true, enabled = !busy, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            if (error) Text(stringResource(R.string.browser_login_save_failed), color = MaterialTheme.colorScheme.error)
        } },
        confirmButton = { TextButton(onClick = { onSave(LoginCredentials(account.text.trim(), password.text)) }, enabled = valid && !busy) {
            Text(stringResource(R.string.browser_login_save))
        } }, dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.browser_login_page_only)) } })
}
