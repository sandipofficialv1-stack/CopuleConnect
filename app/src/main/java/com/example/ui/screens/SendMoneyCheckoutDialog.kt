package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.ApplicationSettingsConfig
import com.example.data.SubscriptionTier
import com.example.ui.theme.BgSurface
import com.example.ui.theme.BgSurfaceElevated
import com.example.ui.theme.BorderRose
import com.example.ui.theme.MonoCodeFamily
import com.example.ui.theme.PinkPrimary
import com.example.ui.theme.RoseMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private val BkashPink = Color(0xFFD81B60)
private val BkashDarkButton = Color(0xFFA80B42)
private val NagadRed = Color(0xFFD91E18)
private val NagadDarkButton = Color(0xFFB3120D)
private val SendMoneyGreenHighlight = Color(0xFF22C55E)
private val SendMoneyGreenFill = Color(0xFFF0FDF4)
private val CheckoutBackdropLight = Color(0xFFF3F5F8)
private val CheckoutSlateText = Color(0xFF334155)
private val CheckoutGoldNumber = Color(0xFFFDE047)

/**
 * Step 1: Payment Option Picker (bKash or Nagad Send Money)
 */
@Composable
fun PaymentOptionPickerDialog(
    tier: SubscriptionTier,
    appSettings: ApplicationSettingsConfig,
    onSelectMethod: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgSurfaceElevated,
        titleContentColor = TextPrimary,
        textContentColor = TextPrimary,
        shape = RoundedCornerShape(22.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Select Payment Option",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Text(
                    text = "${tier.name} • ${tier.durationLabel} • +${tier.lovePoints} LP • ${tier.priceText}",
                    style = MaterialTheme.typography.labelMedium,
                    color = PinkPrimary
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Choose bKash or Nagad to open the Send Money checkout panel:",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                PaymentOptionBrandRow(
                    method = "bKash",
                    subtitle = "Send Money to ${appSettings.bkashNumber.ifBlank { "01581832906" }}",
                    accentColor = BkashPink,
                    onClick = { onSelectMethod("bKash") },
                    testTag = "payment_method_chip_bkash"
                )

                PaymentOptionBrandRow(
                    method = "Nagad",
                    subtitle = "Send Money to ${appSettings.nagadNumber.ifBlank { "01581832906" }}",
                    accentColor = NagadRed,
                    onClick = { onSelectMethod("Nagad") },
                    testTag = "payment_method_chip_nagad"
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("payment_picker_cancel_btn")
            ) {
                Text("Cancel", color = RoseMuted)
            }
        }
    )
}

@Composable
private fun PaymentOptionBrandRow(
    method: String,
    subtitle: String,
    accentColor: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = BgSurface,
        border = BorderStroke(1.4.dp, accentColor.copy(alpha = 0.72f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                BrandLogoCanvas(isNagad = method == "Nagad", modifier = Modifier.size(30.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (method == "Nagad") "নগদ • Nagad (Send Money)" else "bKash • বিকাশ (Send Money)",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = RoseMuted
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Choose $method",
                tint = accentColor
            )
        }
    }
}

/**
 * Step 2: Branded Send Money Checkout Panel (bKash & Nagad)
 * Shows selected package name, highlights "সেন্ড মানি" (Send Money) in bright green box for both wallets,
 * collects Sender Number + Transaction ID, displays dynamic Super Admin Send Money number with Copy button,
 * and submits via the "Processed" action button.
 */
@Composable
fun BrandedSendMoneyCheckoutDialog(
    tier: SubscriptionTier,
    paymentMethod: String,
    appSettings: ApplicationSettingsConfig,
    senderPhone: String,
    onSenderPhoneChange: (String) -> Unit,
    transactionRef: String,
    onTransactionRefChange: (String) -> Unit,
    onCopyNumber: (String) -> Unit,
    onBackToPicker: () -> Unit,
    onDismiss: () -> Unit,
    onProcessed: () -> Unit
) {
    val isNagad = paymentMethod == "Nagad"
    val primaryColor = if (isNagad) NagadRed else BkashPink
    val processedBtnColor = if (isNagad) NagadDarkButton else BkashDarkButton
    val receiverNumber = if (isNagad) {
        appSettings.nagadNumber.ifBlank { "01581832906" }
    } else {
        appSettings.bkashNumber.ifBlank { "01581832906" }
    }
    val numericAmount = tier.priceText.replace(Regex("[^0-9.]"), "").ifBlank { "0" }
    val canSubmit = senderPhone.trim().length >= 6 && transactionRef.trim().isNotBlank()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = CheckoutBackdropLight,
                shadowElevation = 16.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .testTag("branded_send_money_checkout_dialog")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 1. Top Back + Close Strip
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = onBackToPicker,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("checkout_back_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Back to Payment Options",
                                    tint = CheckoutSlateText
                                )
                            }
                            Text(
                                text = "Send Money Checkout",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = CheckoutSlateText
                            )
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("checkout_close_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Close Checkout",
                                    tint = CheckoutSlateText
                                )
                            }
                        }
                    }

                    // 2. Brand Logo Header
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp, horizontal = 16.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BrandLogoCanvas(isNagad = isNagad, modifier = Modifier.size(34.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = if (isNagad) "নগদ  Nagad" else "bKash  বিকাশ",
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.ExtraBold
                                ),
                                color = primaryColor
                            )
                        }
                    }

                    // 3. Selected Package Name & Amount Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White,
                            border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(primaryColor.copy(alpha = 0.12f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AccountBalanceWallet,
                                        contentDescription = null,
                                        tint = primaryColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = tier.name,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = CheckoutSlateText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${tier.durationLabel} • +${tier.lovePoints} LP",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF64748B)
                                    )
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White,
                            border = BorderStroke(1.dp, Color(0xFFE2E8F0))
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "৳ $numericAmount",
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                                    color = CheckoutSlateText
                                )
                            }
                        }
                    }

                    // 4. Main Branded Panel (Send Money Visual Highlight + Inputs + Instructions)
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = primaryColor,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // White Inset Wallet Action Strip: ALWAYS highlights সেন্ড মানি (Send Money)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = Color.White,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        WalletMenuTile(
                                            icon = Icons.AutoMirrored.Rounded.Send,
                                            label = "সেন্ড মানি",
                                            accent = primaryColor,
                                            highlightedSendMoney = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        WalletMenuTile(
                                            icon = Icons.Rounded.PhoneAndroid,
                                            label = "মোবাইল রিচার্জ",
                                            accent = Color(0xFF0F766E),
                                            highlightedSendMoney = false,
                                            modifier = Modifier.weight(1f)
                                        )
                                        WalletMenuTile(
                                            icon = Icons.Rounded.Payments,
                                            label = "ক্যাশ আউট",
                                            accent = Color(0xFF0284C7),
                                            highlightedSendMoney = false,
                                            modifier = Modifier.weight(1f)
                                        )
                                        WalletMenuTile(
                                            icon = if (isNagad) Icons.Rounded.ShoppingCart else Icons.Rounded.ShoppingBag,
                                            label = if (isNagad) "মার্চেন্ট পে" else "পেমেন্ট",
                                            accent = Color(0xFFEA580C),
                                            highlightedSendMoney = false,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Text(
                                        text = "সেন্ড মানি নির্বাচন করুন",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                                        color = primaryColor,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }

                            // Sender Number Input
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = "আপনার ${if (isNagad) "Nagad" else "bKash"} সেন্ডার নম্বর দিন",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = senderPhone,
                                    onValueChange = onSenderPhoneChange,
                                    placeholder = {
                                        Text("01XXXXXXXXX (Sender Number)", color = Color(0xFF94A3B8))
                                    },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = Color.White,
                                        unfocusedContainerColor = Color.White,
                                        focusedTextColor = Color(0xFF0F172A),
                                        unfocusedTextColor = Color(0xFF0F172A),
                                        focusedBorderColor = CheckoutGoldNumber,
                                        unfocusedBorderColor = Color.White,
                                        cursorColor = primaryColor
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("payment_phone_input")
                                )
                            }

                            // Transaction ID Input
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = "ট্রানজেকশন আইডি দিন",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = transactionRef,
                                    onValueChange = onTransactionRefChange,
                                    placeholder = {
                                        Text("ট্রানজেকশন আইডি দিন (TrxID)", color = Color(0xFF94A3B8))
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = Color.White,
                                        unfocusedContainerColor = Color.White,
                                        focusedTextColor = Color(0xFF0F172A),
                                        unfocusedTextColor = Color(0xFF0F172A),
                                        focusedBorderColor = CheckoutGoldNumber,
                                        unfocusedBorderColor = Color.White,
                                        cursorColor = primaryColor
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("payment_trx_input")
                                )
                            }

                            // Send Money Instructions
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CheckoutBulletRow(
                                    text = if (isNagad) {
                                        "*167# ডায়াল করে আপনার NAGAD মোবাইল মেনুতে যান অথবা NAGAD অ্যাপে যান।"
                                    } else {
                                        "*247# ডায়াল করে আপনার bKash মোবাইল মেনুতে যান অথবা bKash অ্যাপ খুলুন।"
                                    }
                                )
                                HorizontalDivider(color = Color.White.copy(alpha = 0.28f))

                                CheckoutBulletRow(
                                    text = "Send Money (সেন্ড মানি) -এ ক্লিক করুন।"
                                )
                                HorizontalDivider(color = Color.White.copy(alpha = 0.28f))

                                // Receiver Number Row + Copy Button
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text("•", color = Color.White, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = "এই নম্বরে টাকা পাঠান",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White
                                    )
                                    Text(
                                        text = receiverNumber,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontFamily = MonoCodeFamily,
                                            fontWeight = FontWeight.ExtraBold
                                        ),
                                        color = CheckoutGoldNumber
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color.Black.copy(alpha = 0.25f),
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { onCopyNumber(receiverNumber) }
                                            .testTag("payment_receiver_copy_box")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ContentCopy,
                                                contentDescription = "Copy Send Money Number",
                                                tint = Color.White,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Text(
                                                text = "কপি",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.28f))

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text("•", color = Color.White, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = "টাকার পরিমাণ:",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White
                                    )
                                    Text(
                                        text = numericAmount,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.ExtraBold),
                                        color = CheckoutGoldNumber
                                    )
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.28f))

                                CheckoutBulletRow(
                                    text = "নিশ্চিত করে এখন আপনার ${if (isNagad) "NAGAD" else "bKash"} PIN লিখুন ও টাকা পাঠান।"
                                )
                                HorizontalDivider(color = Color.White.copy(alpha = 0.28f))

                                CheckoutBulletRow(
                                    text = "সেন্ডার নম্বর এবং ট্রানজেকশন আইডি লিখে Processed চাপুন।"
                                )

                                if (appSettings.paymentInstructions.isNotBlank()) {
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.28f))
                                    CheckoutBulletRow(text = "বিশেষ নির্দেশনা: ${appSettings.paymentInstructions}")
                                }
                            }
                        }
                    }

                    // 5. Processed Submit Button
                    Button(
                        onClick = onProcessed,
                        enabled = canSubmit,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = processedBtnColor,
                            contentColor = Color.White,
                            disabledContainerColor = processedBtnColor.copy(alpha = 0.42f),
                            disabledContentColor = Color.White.copy(alpha = 0.72f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("submit_payment_request_btn")
                    ) {
                        Text(
                            text = "Processed",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.4.sp
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WalletMenuTile(
    icon: ImageVector,
    label: String,
    accent: Color,
    highlightedSendMoney: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
            .then(
                if (highlightedSendMoney) {
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(SendMoneyGreenFill)
                        .border(2.5.dp, SendMoneyGreenHighlight, RoundedCornerShape(10.dp))
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                        .testTag("send_money_green_highlight_box")
                } else {
                    Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                }
            )
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (highlightedSendMoney) FontWeight.ExtraBold else FontWeight.Medium,
                fontSize = 10.sp
            ),
            color = CheckoutSlateText,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CheckoutBulletRow(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("•", color = Color.White, fontWeight = FontWeight.Bold)
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
            color = Color.White
        )
    }
}

@Composable
private fun BrandLogoCanvas(
    isNagad: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas
        if (isNagad) {
            drawCircle(color = NagadRed, radius = minOf(w, h) * 0.46f)
            drawCircle(
                color = Color(0xFFF59E0B),
                radius = minOf(w, h) * 0.25f,
                center = Offset(w * 0.54f, h * 0.46f)
            )
            drawCircle(
                color = Color.White,
                radius = minOf(w, h) * 0.11f,
                center = Offset(w * 0.50f, h * 0.50f)
            )
        } else {
            // bKash origami bird emblem
            val wingTop = Path().apply {
                moveTo(w * 0.16f, h * 0.18f)
                lineTo(w * 0.68f, h * 0.42f)
                lineTo(w * 0.44f, h * 0.62f)
                close()
            }
            val wingTail = Path().apply {
                moveTo(w * 0.68f, h * 0.42f)
                lineTo(w * 0.90f, h * 0.34f)
                lineTo(w * 0.56f, h * 0.78f)
                close()
            }
            val wingLower = Path().apply {
                moveTo(w * 0.44f, h * 0.62f)
                lineTo(w * 0.68f, h * 0.42f)
                lineTo(w * 0.30f, h * 0.88f)
                close()
            }
            drawPath(wingTop, color = Color(0xFFE2136E))
            drawPath(wingTail, color = Color(0xFFAD1457))
            drawPath(wingLower, color = Color(0xFFF06292))
        }
    }
}
