package nl.haidonovan.haimedia.ui

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material3.LocalTextStyle

/**
 * OutlinedTextField that works with a TV remote: on TV the keyboard does not pop up as soon as the field gets focus
 * (only on OK), and ↑/↓ leave the field instead of getting stuck in it. On phones it is a plain OutlinedTextField.
 */
@Composable
fun HaiTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textStyle: TextStyle = LocalTextStyle.current,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    shape: Shape = OutlinedTextFieldDefaults.shape,
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors(),
) {
    val tv = LocalIsTv.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    // TV keyboards (Gboard TV) pop up as soon as an editable field gets focus. So on TV the field stays read-only
    // (no input session, no keyboard) until OK is pressed, and goes back to read-only when focus leaves.
    var editing by remember { mutableStateOf(false) }
    LaunchedEffect(editing) { if (editing) keyboard?.show() }
    val tvModifier = if (!tv) Modifier else Modifier
        .onFocusChanged { if (!it.isFocused) editing = false }
        .onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (e.key) {
                Key.DirectionDown -> { keyboard?.hide(); editing = false; focus.moveFocus(FocusDirection.Down) }
                Key.DirectionUp -> { keyboard?.hide(); editing = false; focus.moveFocus(FocusDirection.Up) }
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> if (!editing && enabled) { editing = true; true } else false
                else -> false
            }
        }
    OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = modifier.then(tvModifier), enabled = enabled,
        readOnly = tv && !editing,
        textStyle = textStyle, label = label, placeholder = placeholder, leadingIcon = leadingIcon, trailingIcon = trailingIcon,
        supportingText = supportingText, isError = isError, visualTransformation = visualTransformation,
        keyboardOptions = if (tv) keyboardOptions.copy(showKeyboardOnFocus = false) else keyboardOptions,
        keyboardActions = keyboardActions, singleLine = singleLine, shape = shape, colors = colors,
    )
}

/**
 * TV: when this part of the screen appears, the first focusable thing in it gets focus (a remote needs a starting
 * point; otherwise focus falls back to the rail). Re-runs when [key] changes. No-op on phones.
 */
@Composable
fun Modifier.tvAutoFocus(key: Any? = Unit): Modifier {
    if (!LocalIsTv.current) return this
    val requester = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(key) { kotlinx.coroutines.delay(150); runCatching { requester.requestFocus() } }
    return this.then(Modifier.focusRequester(requester).focusGroup())
}
