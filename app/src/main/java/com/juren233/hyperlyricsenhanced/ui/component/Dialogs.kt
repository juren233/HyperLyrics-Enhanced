package com.juren233.hyperlyricsenhanced.ui.component

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.CustomUpdateInterval
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import com.juren233.hyperlyricsenhanced.ui.component.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun NumberInputDialog(
    show: Boolean,
    title: String,
    label: String,
    useLabelAsPlaceholder: Boolean = false,
    initialValue: Int,
    min: Int,
    max: Int,
    onDismiss: () -> Unit,
    /** 给了就不再把超范围的值夹到边界：弹出这句提示，弹窗留着，不保存。 */
    outOfRangeMessage: String? = null,
    onConfirm: (Int) -> Unit
) {
    val context = LocalContext.current
    var inputValue by remember { mutableStateOf(initialValue.toString()) }
    LaunchedEffect(show, initialValue) {
        if (show) inputValue = initialValue.toString()
    }

    AppWindowDialog(title = title, show = show, onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
            TextField(
                value = inputValue,
                onValueChange = { newValue -> if (newValue.all { it.isDigit() }) inputValue = newValue },
                label = label,
                useLabelAsPlaceholder = useLabelAsPlaceholder,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                maxLines = 1
            )
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                TextButton(text = stringResource(id = R.string.cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(20.dp))
                TextButton(
                    text = stringResource(id = R.string.confirm),
                    onClick = {
                        val value = inputValue.toIntOrNull()
                        when {
                            outOfRangeMessage != null && (value == null || value !in min..max) ->
                                Toast.makeText(context, outOfRangeMessage, Toast.LENGTH_SHORT).show()
                            value != null -> {
                                onConfirm(value.coerceIn(min, max))
                                onDismiss()
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary()
                )
            }
        }
    }
}

/** 选「自定义」后在下拉下方展开的独立设置行，动效与「提前预览下一句」等子项保持一致。 */
@Composable
fun CustomUpdateIntervalRow(
    visible: Boolean,
    hours: Int,
    onClick: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = SectionEnter,
        exit = SectionExit,
    ) {
        ArrowPreference(
            title = stringResource(R.string.update_interval_custom_title),
            endActions = {
                Text(
                    stringResource(R.string.update_interval_custom_hours, hours),
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            },
            onClick = onClick,
        )
    }
}

/** 「自动更新频率」的「自定义」弹窗：模块自动更新和插件自动更新共用，按整数小时填，范围 1–720。 */
@Composable
fun CustomUpdateIntervalDialog(
    show: Boolean,
    initialHours: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    NumberInputDialog(
        show = show,
        title = stringResource(R.string.update_interval_custom_title),
        label = stringResource(R.string.update_interval_custom_label),
        initialValue = initialHours,
        min = CustomUpdateInterval.MIN_HOURS,
        max = CustomUpdateInterval.MAX_HOURS,
        onDismiss = onDismiss,
        outOfRangeMessage = stringResource(R.string.update_interval_custom_out_of_range),
        onConfirm = onConfirm,
    )
}

@Composable
fun NumberRangeInputDialog(
    show: Boolean,
    title: String,
    minLabel: String,
    maxLabel: String,
    initialMinValue: Int,
    initialMaxValue: Int,
    allowedMin: Int,
    allowedMax: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit,
) {
    var minInputValue by remember { mutableStateOf(initialMinValue.toString()) }
    var maxInputValue by remember { mutableStateOf(initialMaxValue.toString()) }
    LaunchedEffect(show, initialMinValue, initialMaxValue) {
        if (show) {
            minInputValue = initialMinValue.toString()
            maxInputValue = initialMaxValue.toString()
        }
    }

    AppWindowDialog(title = title, show = show, onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
            TextField(
                value = minInputValue,
                onValueChange = { newValue ->
                    if (newValue.all(Char::isDigit)) minInputValue = newValue
                },
                label = minLabel,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                maxLines = 1,
            )
            Spacer(modifier = Modifier.height(12.dp))
            TextField(
                value = maxInputValue,
                onValueChange = { newValue ->
                    if (newValue.all(Char::isDigit)) maxInputValue = newValue
                },
                label = maxLabel,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                maxLines = 1,
            )
            Spacer(modifier = Modifier.height(24.dp))
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                TextButton(
                    text = stringResource(id = R.string.cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(20.dp))
                TextButton(
                    text = stringResource(id = R.string.confirm),
                    onClick = {
                        val enteredMin = minInputValue.toIntOrNull() ?: return@TextButton
                        val enteredMax = maxInputValue.toIntOrNull() ?: return@TextButton
                        val clampedMin = enteredMin.coerceIn(allowedMin, allowedMax)
                        val clampedMax = enteredMax.coerceIn(allowedMin, allowedMax)
                        onConfirm(
                            minOf(clampedMin, clampedMax),
                            maxOf(clampedMin, clampedMax),
                        )
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}

@Composable
fun FloatRangeInputDialog(
    show: Boolean,
    title: String,
    minLabel: String,
    maxLabel: String,
    initialMinValue: Float,
    initialMaxValue: Float,
    allowedMin: Float,
    allowedMax: Float,
    onDismiss: () -> Unit,
    onConfirm: (Float, Float) -> Unit,
) {
    var minInputValue by remember { mutableStateOf(initialMinValue.toString()) }
    var maxInputValue by remember { mutableStateOf(initialMaxValue.toString()) }
    LaunchedEffect(show, initialMinValue, initialMaxValue) {
        if (show) {
            minInputValue = initialMinValue.toString()
            maxInputValue = initialMaxValue.toString()
        }
    }
    val acceptsDecimal = { value: String ->
        value.count { it == '.' } <= 1 && value.all { it.isDigit() || it == '.' }
    }

    AppWindowDialog(title = title, show = show, onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
            TextField(
                value = minInputValue,
                onValueChange = { if (acceptsDecimal(it)) minInputValue = it },
                label = minLabel,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                maxLines = 1,
            )
            Spacer(modifier = Modifier.height(12.dp))
            TextField(
                value = maxInputValue,
                onValueChange = { if (acceptsDecimal(it)) maxInputValue = it },
                label = maxLabel,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                maxLines = 1,
            )
            Spacer(modifier = Modifier.height(24.dp))
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                TextButton(
                    text = stringResource(id = R.string.cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(20.dp))
                TextButton(
                    text = stringResource(id = R.string.confirm),
                    onClick = {
                        val enteredMin = minInputValue.toFloatOrNull() ?: return@TextButton
                        val enteredMax = maxInputValue.toFloatOrNull() ?: return@TextButton
                        val clampedMin = enteredMin.coerceIn(allowedMin, allowedMax)
                        val clampedMax = enteredMax.coerceIn(allowedMin, allowedMax)
                        onConfirm(
                            minOf(clampedMin, clampedMax),
                            maxOf(clampedMin, clampedMax),
                        )
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}

@Composable
fun TextInputDialog(
    show: Boolean,
    title: String,
    initialValue: String,
    label: String = title,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    confirmText: String = stringResource(id = R.string.confirm),
    /** Confirm stays disabled while this returns false. */
    isValid: (String) -> Boolean = { true },
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var inputValue by remember { mutableStateOf(initialValue) }
    LaunchedEffect(show, initialValue) {
        if (show) inputValue = initialValue
    }

    AppWindowDialog(title = title, show = show, onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
            TextField(
                value = inputValue,
                onValueChange = { inputValue = it },
                label = label,
                keyboardOptions = keyboardOptions,
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                maxLines = 15
            )
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                TextButton(text = stringResource(id = R.string.cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(20.dp))
                TextButton(
                    text = confirmText,
                    onClick = { onConfirm(inputValue); onDismiss() },
                    enabled = isValid(inputValue),
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary()
                )
            }
        }
    }
}

@Composable
fun SimpleDialog(
    show: Boolean,
    title: String,
    summary: String? = null,
    confirmText: String = stringResource(id = R.string.confirm),
    cancelText: String = stringResource(id = R.string.cancel),
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AppWindowDialog(
        title = title,
        summary = summary,
        show = show,
        onDismissRequest = onDismiss
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(text = cancelText, onClick = onDismiss, modifier = Modifier.weight(1f))
            Spacer(modifier = Modifier.width(20.dp))
            TextButton(
                text = confirmText,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier.weight(1f),
                onClick = {
                    onConfirm()
                    onDismiss()
                }
            )
        }
    }
}

@Composable
fun FloatInputDialog(
    show: Boolean,
    title: String,
    label: String,
    initialValue: Float,
    min: Float,
    max: Float,
    onDismiss: () -> Unit,
    onConfirm: (Float) -> Unit
) {
    var inputValue by remember { mutableStateOf(initialValue.toString()) }
    LaunchedEffect(show, initialValue) {
        if (show) inputValue = initialValue.toString()
    }

    AppWindowDialog(title = title, show = show, onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
            TextField(
                value = inputValue,
                onValueChange = { newValue -> if (newValue.all { it.isDigit() || it == '.' }) inputValue = newValue },
                label = label,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                maxLines = 1
            )
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                TextButton(text = stringResource(id = R.string.cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(20.dp))
                TextButton(
                    text = stringResource(id = R.string.confirm),
                    onClick = {
                        inputValue.toFloatOrNull()?.let {
                            onConfirm(it.coerceIn(min, max))
                            onDismiss()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary()
                )
            }
        }
    }
}

@Composable
fun PaddingInputDialog(
    show: Boolean,
    title: String,
    initialLeft: Int,
    initialRight: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit
) {
    var leftValue by remember { mutableStateOf(initialLeft.toString()) }
    var rightValue by remember { mutableStateOf(initialRight.toString()) }
    LaunchedEffect(show, initialLeft, initialRight) {
        if (show) {
            leftValue = initialLeft.toString()
            rightValue = initialRight.toString()
        }
    }

    AppWindowDialog(title = title, show = show, onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
            val filter = { text: String ->
                if (text == "-" || text.isEmpty()) true
                else text.toIntOrNull() != null
            }
            TextField(
                value = leftValue,
                onValueChange = { if (filter(it)) leftValue = it },
                label = stringResource(id = R.string.label_left_padding_range),
                useLabelAsPlaceholder = false,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(12.dp))
            TextField(
                value = rightValue,
                onValueChange = { if (filter(it)) rightValue = it },
                label = stringResource(id = R.string.label_right_padding_range),
                useLabelAsPlaceholder = false,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                TextButton(text = stringResource(id = R.string.cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(20.dp))
                TextButton(
                    text = stringResource(id = R.string.confirm),
                    onClick = {
                        val l = leftValue.toIntOrNull() ?: 0
                        val r = rightValue.toIntOrNull() ?: 0
                        onConfirm(l.coerceIn(-50, 100), r.coerceIn(-50, 100))
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary()
                )
            }
        }
    }
}
