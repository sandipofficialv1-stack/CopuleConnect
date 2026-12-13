package com.example.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.AdminManagedUserRow
import com.example.data.ApplicationSettingsConfig
import com.example.data.DynamicRewardRule
import com.example.data.DynamicSubscriptionPackage
import com.example.data.PaymentRequestRecord
import com.example.data.RewardClaimRecord
import com.example.data.UserSubscriptionRecord
import com.example.data.WalletTransactionRecord

// 9. SUBSCRIPTIONS (Unlimited Add / Edit / Delete)
@Composable
fun AdminSubscriptionsScreen(
    packages: List<DynamicSubscriptionPackage>,
    onUpsertPackage: (DynamicSubscriptionPackage) -> Unit,
    onDeletePackage: (String) -> Unit,
    onNavigateBanners: () -> Unit
) {
    var editingId by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var durationLabel by rememberSaveable { mutableStateOf("7 Days") }
    var days by rememberSaveable { mutableStateOf("7") }
    var coins by rememberSaveable { mutableStateOf("210") }
    var priceBdt by rememberSaveable { mutableStateOf("149") }
    var adminLoginsLabel by rememberSaveable { mutableStateOf("Unlimited Admin Logins") }
    var fileIncluded by rememberSaveable { mutableStateOf(true) }
    var goldAccent by rememberSaveable { mutableStateOf(true) }
    var active by rememberSaveable { mutableStateOf(true) }
    var sortOrder by rememberSaveable { mutableStateOf("1") }

    fun resetForm() {
        editingId = ""
        name = ""
        durationLabel = "7 Days"
        days = "7"
        coins = "210"
        priceBdt = "149"
        adminLoginsLabel = "Unlimited Admin Logins"
        fileIncluded = true
        goldAccent = true
        active = true
        sortOrder = (packages.size + 1).toString()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard(borderColor = AdminGreenNeon.copy(alpha = 0.6f)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (editingId.isBlank()) "Add Unlimited Subscription Package" else "Edit Package", style = MaterialTheme.typography.titleMedium, color = AdminGreenNeon)
                if (editingId.isNotBlank()) {
                    AdminOutlinedButton("New", onClick = ::resetForm)
                }
            }
            AdminField(name, { name = it }, "Package Name (e.g., VIP Couple)", testTag = "admin_pkg_name_input")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminField(durationLabel, { durationLabel = it }, "Duration Label", modifier = Modifier.weight(1f))
                AdminField(days, { days = it }, "Days", modifier = Modifier.weight(0.6f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminField(coins, { coins = it }, "Coins (LP)", modifier = Modifier.weight(1f))
                AdminField(priceBdt, { priceBdt = it }, "Price (BDT)", modifier = Modifier.weight(1f))
                AdminField(sortOrder, { sortOrder = it }, "Order", modifier = Modifier.weight(0.7f))
            }
            AdminField(adminLoginsLabel, { adminLoginsLabel = it }, "Admin Logins Label")
            AdminToggleRow("File Manager Included", fileIncluded, { fileIncluded = it })
            AdminToggleRow("Gold Premium Badge", goldAccent, { goldAccent = it })
            AdminToggleRow("Active & Visible to Users", active, { active = it })
            AdminNeonButton(
                text = if (editingId.isBlank()) "Create Package" else "Save Package Changes",
                enabled = name.isNotBlank(),
                onClick = {
                    val p = priceBdt.toDoubleOrNull() ?: 149.0
                    onUpsertPackage(
                        DynamicSubscriptionPackage(
                            id = editingId,
                            name = name.trim(),
                            durationLabel = durationLabel.trim(),
                            durationDays = days.toIntOrNull() ?: 7,
                            lovePoints = coins.toIntOrNull() ?: 210,
                            priceBdt = p,
                            priceText = "৳${p.toInt()}",
                            fileManagerIncluded = fileIncluded,
                            adminLoginsLabel = adminLoginsLabel.trim(),
                            goldAccent = goldAccent,
                            active = active,
                            sortOrder = sortOrder.toIntOrNull() ?: (packages.size + 1)
                        )
                    )
                    resetForm()
                },
                testTag = "admin_save_pkg_btn"
            )
            AdminOutlinedButton("Manage Subscription Promo Banners", onClick = onNavigateBanners, accentColor = AdminCyanNeon, textColor = AdminCyanNeon, modifier = Modifier.fillMaxWidth())
        }

        AdminCard {
            Text("Configured Packages (${packages.size})", style = MaterialTheme.typography.titleMedium, color = AdminTextPrimary)
            if (packages.isEmpty()) {
                Text("No custom Firestore packages yet; default fallback tiers are shown to users.", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
            }
            packages.forEach { pkg ->
                AdminCard(borderColor = if (pkg.active) AdminGreenNeon.copy(alpha = 0.55f) else AdminRedNeon.copy(alpha = 0.55f)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${pkg.name} • ${pkg.durationLabel} (${pkg.priceText})", style = MaterialTheme.typography.titleSmall, color = AdminTextPrimary)
                            Text("+${pkg.lovePoints} LP • ${pkg.adminLoginsLabel} • Sort #${pkg.sortOrder}", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
                        }
                        AdminStatusBadge(if (pkg.active) "ACTIVE" else "HIDDEN", if (pkg.active) AdminGreenNeon else AdminRedNeon)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AdminOutlinedButton(
                            text = "Edit",
                            onClick = {
                                editingId = pkg.id
                                name = pkg.name
                                durationLabel = pkg.durationLabel
                                days = pkg.durationDays.toString()
                                coins = pkg.lovePoints.toString()
                                priceBdt = pkg.priceBdt.toInt().toString()
                                adminLoginsLabel = pkg.adminLoginsLabel
                                fileIncluded = pkg.fileManagerIncluded
                                goldAccent = pkg.goldAccent
                                active = pkg.active
                                sortOrder = pkg.sortOrder.toString()
                            },
                            accentColor = AdminGreenNeon,
                            textColor = AdminGreenNeon,
                            modifier = Modifier.weight(1f)
                        )
                        AdminNeonButton("Delete", isDanger = true, onClick = { onDeletePackage(pkg.id) }, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

// 10. FREE REWARDS (Add / Edit / Delete + Claims)
@Composable
fun AdminFreeRewardsScreen(
    rewards: List<DynamicRewardRule>,
    rewardClaims: List<RewardClaimRecord>,
    onUpsertReward: (DynamicRewardRule) -> Unit,
    onDeleteReward: (String) -> Unit
) {
    var editingId by rememberSaveable { mutableStateOf("") }
    var rewardKey by rememberSaveable { mutableStateOf("CUSTOM_DAILY_BONUS") }
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("Daily reward challenge") }
    var coins by rememberSaveable { mutableStateOf("15") }
    var expiryDays by rememberSaveable { mutableStateOf("2") }
    var targetReq by rememberSaveable { mutableStateOf("1") }
    var repeatable by rememberSaveable { mutableStateOf(true) }
    var active by rememberSaveable { mutableStateOf(true) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard(borderColor = AdminGreenNeon.copy(alpha = 0.6f)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (editingId.isBlank()) "Create Dynamic Reward" else "Edit Reward", style = MaterialTheme.typography.titleMedium, color = AdminGreenNeon)
                if (editingId.isNotBlank()) AdminOutlinedButton("New", onClick = { editingId = ""; title = "" })
            }
            AdminField(rewardKey, { rewardKey = it }, "Reward Key")
            AdminField(title, { title = it }, "Reward Title")
            AdminField(description, { description = it }, "Description")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminField(coins, { coins = it }, "Coins", modifier = Modifier.weight(1f))
                AdminField(expiryDays, { expiryDays = it }, "Expiry Days", modifier = Modifier.weight(1f))
                AdminField(targetReq, { targetReq = it }, "Target", modifier = Modifier.weight(0.8f))
            }
            AdminToggleRow("Repeatable Daily", repeatable, { repeatable = it })
            AdminToggleRow("Reward Active", active, { active = it })
            AdminNeonButton(
                text = "Save Reward Rule",
                enabled = rewardKey.isNotBlank() && title.isNotBlank(),
                onClick = {
                    val cleanKey = rewardKey.trim()
                    onUpsertReward(
                        DynamicRewardRule(
                            id = editingId.ifBlank { cleanKey },
                            rewardKey = cleanKey,
                            title = title.trim(),
                            description = description.trim(),
                            coins = coins.toIntOrNull() ?: 15,
                            expiryDays = expiryDays.toIntOrNull() ?: 2,
                            active = active,
                            repeatableDaily = repeatable,
                            targetRequirement = targetReq.toIntOrNull() ?: 1
                        )
                    )
                    editingId = ""
                    title = ""
                }
            )
        }

        rewards.forEach { r ->
            AdminCard(borderColor = if (r.active) AdminGreenNeon.copy(alpha = 0.5f) else AdminRedNeon.copy(alpha = 0.5f)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(r.title, style = MaterialTheme.typography.titleSmall, color = AdminTextPrimary)
                        Text("${r.rewardKey} • +${r.coins} LP (${r.expiryDays}d)", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
                    }
                    AdminStatusBadge(if (r.active) "ON" else "OFF", if (r.active) AdminGreenNeon else AdminRedNeon)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AdminOutlinedButton(
                        text = "Edit",
                        onClick = {
                            editingId = r.id
                            rewardKey = r.rewardKey
                            title = r.title
                            description = r.description
                            coins = r.coins.toString()
                            expiryDays = r.expiryDays.toString()
                            targetReq = r.targetRequirement.toString()
                            repeatable = r.repeatableDaily
                            active = r.active
                        },
                        accentColor = AdminGreenNeon,
                        textColor = AdminGreenNeon,
                        modifier = Modifier.weight(1f)
                    )
                    AdminNeonButton("Delete", isDanger = true, onClick = { onDeleteReward(r.id) }, modifier = Modifier.weight(1f))
                }
            }
        }

        AdminCard {
            Text("Recent Reward Claims (${rewardClaims.size})", style = MaterialTheme.typography.titleMedium, color = AdminCyanNeon)
            rewardClaims.take(15).forEach { c ->
                Text("• ${c.rewardKey}: +${c.coinsGranted} LP -> ${c.userId} (${c.dayKey})", style = MaterialTheme.typography.labelSmall, color = AdminTextMuted)
            }
        }
    }
}

// 11. PAYMENTS QUEUE (bKash / Nagad + Copy + Approve/Reject + Receiver Numbers Config)
@Composable
fun AdminPaymentsScreen(
    paymentRequests: List<PaymentRequestRecord>,
    appSettings: ApplicationSettingsConfig,
    onApprove: (PaymentRequestRecord, String) -> Unit,
    onReject: (PaymentRequestRecord, String) -> Unit,
    onFeedback: (String) -> Unit,
    onSaveAppSettings: (ApplicationSettingsConfig) -> Unit = {}
) {
    var statusTab by rememberSaveable { mutableStateOf("PENDING") }
    var noteById by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var showNumberEditor by rememberSaveable { mutableStateOf(false) }
    var bkashDraft by rememberSaveable(appSettings.bkashNumber) { mutableStateOf(appSettings.bkashNumber) }
    var nagadDraft by rememberSaveable(appSettings.nagadNumber) { mutableStateOf(appSettings.nagadNumber) }
    var instructionsDraft by rememberSaveable(appSettings.paymentInstructions) { mutableStateOf(appSettings.paymentInstructions) }
    val shown = remember(paymentRequests, statusTab) {
        if (statusTab == "ALL") paymentRequests else paymentRequests.filter { it.status == statusTab }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("bKash & Nagad Verification Queue (${shown.size})", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
                    Text("Send Money Receivers: bKash ${appSettings.bkashNumber} • Nagad ${appSettings.nagadNumber}", style = MaterialTheme.typography.labelSmall, color = AdminGreenNeon)
                }
                AdminOutlinedButton(
                    text = if (showNumberEditor) "Hide" else "Edit Numbers",
                    onClick = { showNumberEditor = !showNumberEditor },
                    accentColor = AdminCyanNeon,
                    textColor = AdminCyanNeon
                )
            }
            if (showNumberEditor) {
                AdminField(bkashDraft, { bkashDraft = it }, "bKash Send Money Number")
                AdminField(nagadDraft, { nagadDraft = it }, "Nagad Send Money Number")
                AdminField(instructionsDraft, { instructionsDraft = it }, "Send Money Instructions", singleLine = false)
                AdminNeonButton(
                    text = "Save Receiver Numbers & Instructions",
                    onClick = {
                        onSaveAppSettings(
                            appSettings.copy(
                                bkashNumber = bkashDraft.trim(),
                                nagadNumber = nagadDraft.trim(),
                                paymentInstructions = instructionsDraft.trim()
                            )
                        )
                        showNumberEditor = false
                    },
                    testTag = "admin_save_send_money_numbers_btn"
                )
            }
            AdminFilterChipsRow(listOf("PENDING", "APPROVED", "REJECTED", "ALL"), statusTab, { statusTab = it })
        }

        if (shown.isEmpty()) {
            AdminCard { Text("No payment requests in $statusTab queue.", style = MaterialTheme.typography.bodyMedium, color = AdminTextMuted) }
        } else {
            shown.forEach { req ->
                val badgeColor = when (req.status) {
                    "APPROVED" -> AdminGreenNeon
                    "REJECTED" -> AdminRedNeon
                    else -> AdminAmberNeon
                }
                AdminCard(borderColor = badgeColor.copy(alpha = 0.65f)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${req.tierName} • ${req.paymentMethod} • ৳${req.amountBdt.toInt()}", style = MaterialTheme.typography.titleMedium, color = AdminTextPrimary)
                            Text("UID #${req.uidNumber ?: "---"} • ${req.userEmail}", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
                        }
                        AdminStatusBadge(req.status, badgeColor)
                    }
                    Text("Grant: +${req.lovePoints} LP (${req.durationDays}d)", style = MaterialTheme.typography.labelLarge, color = AdminGreenNeon)
                    CopyableFieldRow("Transaction ID (TrxID)", req.transactionRef, onFeedback, valueColor = AdminCyanNeon)
                    CopyableFieldRow("Sender Number", req.senderPhone, onFeedback)
                    CopyableFieldRow("Firebase UID", req.userId, onFeedback)

                    if (req.status == "PENDING") {
                        val note = noteById[req.id].orEmpty()
                        AdminField(note, { noteById = noteById + (req.id to it) }, "Admin Review Note")
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AdminNeonButton("Approve", onClick = { onApprove(req, note) }, modifier = Modifier.weight(1f), testTag = "admin_approve_payment_${req.id}")
                            AdminNeonButton("Reject", isDanger = true, onClick = { onReject(req, note) }, modifier = Modifier.weight(1f), testTag = "admin_reject_payment_${req.id}")
                        }
                    } else if (req.adminNote.isNotBlank()) {
                        Text("Note: ${req.adminNote}", style = MaterialTheme.typography.labelSmall, color = AdminTextMuted)
                    }
                }
            }
        }
    }
}

// 12. COIN WALLET LEDGER (Separate Credit / Debit / Gift Buttons + Existing Balance Preview)
@Composable
fun AdminCoinWalletScreen(
    managedUsers: List<AdminManagedUserRow>,
    transactions: List<WalletTransactionRecord>,
    onSeparateWalletAction: (targetUid: String, actionType: String, amount: Int, days: Int, reason: String) -> Unit,
    onFeedback: (String) -> Unit
) {
    var searchUid by rememberSaveable { mutableStateOf("") }
    var coinAmount by rememberSaveable { mutableStateOf("50") }
    var validityDays by rememberSaveable { mutableStateOf("7") }
    var reason by rememberSaveable { mutableStateOf("Super Admin adjustment") }

    val matchedUser = remember(managedUsers, searchUid) {
        val q = searchUid.trim().lowercase()
        if (q.isEmpty()) null else managedUsers.firstOrNull {
            it.user.userId.lowercase() == q ||
                it.user.uidNumber?.toString() == q ||
                it.user.email.orEmpty().lowercase() == q
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard(borderColor = AdminGreenNeon.copy(alpha = 0.6f)) {
            Text("Separate Coin Credit / Debit / Gift", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
            AdminField(searchUid, { searchUid = it }, "Target Firebase UID, Numeric UID #, or Email", testTag = "admin_coin_target_input")
            if (matchedUser != null) {
                val bal = matchedUser.wallet?.balance ?: matchedUser.user.lovePoints
                val exp = matchedUser.wallet?.lovePointsExpiresAtMillis ?: matchedUser.user.lovePointsExpiresAtMillis
                AdminCard(containerColor = AdminBgBlack, borderColor = AdminCyanNeon) {
                    Text("${matchedUser.user.displayName} (#${matchedUser.user.uidNumber ?: "---"})", style = MaterialTheme.typography.titleSmall, color = AdminTextPrimary)
                    Text("Existing Balance: $bal LP", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = AdminGreenNeon)
                    Text("Current Expiry: ${formatAdminTimestamp(exp)}", style = MaterialTheme.typography.labelSmall, color = AdminTextMuted)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminField(coinAmount, { coinAmount = it }, "Coins Amount", modifier = Modifier.weight(1f), testTag = "admin_coin_amount_input")
                AdminField(validityDays, { validityDays = it }, "Validity Days (+)", modifier = Modifier.weight(1f))
            }
            AdminField(reason, { reason = it }, "Ledger Reason")
            val resolvedUid = matchedUser?.user?.userId?.ifBlank { matchedUser.user.id } ?: searchUid.trim()
            val amt = coinAmount.toIntOrNull() ?: 0
            val d = validityDays.toIntOrNull() ?: 0
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminNeonButton(
                    text = "Credit Coins (+)",
                    enabled = resolvedUid.isNotBlank() && amt > 0,
                    onClick = { onSeparateWalletAction(resolvedUid, "CREDIT", amt, d, reason) },
                    modifier = Modifier.weight(1f),
                    testTag = "admin_credit_coins_btn"
                )
                AdminNeonButton(
                    text = "Debit Coins (-)",
                    isDanger = true,
                    enabled = resolvedUid.isNotBlank() && amt > 0,
                    onClick = { onSeparateWalletAction(resolvedUid, "DEBIT", amt, 0, reason) },
                    modifier = Modifier.weight(1f),
                    testTag = "admin_debit_coins_btn"
                )
            }
            AdminOutlinedButton(
                text = "Gift Bonus Coins (+$amt LP & +$d d)",
                enabled = resolvedUid.isNotBlank() && amt > 0,
                onClick = { onSeparateWalletAction(resolvedUid, "GIFT", amt, d.coerceAtLeast(1), "Gift: $reason") },
                accentColor = AdminCyanNeon,
                textColor = AdminCyanNeon,
                modifier = Modifier.fillMaxWidth(),
                testTag = "admin_gift_coins_btn"
            )
        }

        AdminCard {
            Text("Wallet Transactions Ledger (${transactions.size})", style = MaterialTheme.typography.titleMedium, color = AdminTextPrimary)
            transactions.take(30).forEach { tx ->
                HorizontalDivider(color = AdminDivider)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${tx.source} • ${tx.reason}", style = MaterialTheme.typography.bodySmall, color = AdminTextPrimary)
                        Text("${tx.userId} • ${tx.balanceBefore} -> ${tx.balanceAfter} LP", style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = AdminTextMuted)
                    }
                    AdminStatusBadge(if (tx.delta >= 0) "+${tx.delta}" else "${tx.delta}", if (tx.delta >= 0) AdminGreenNeon else AdminRedNeon)
                }
            }
        }
    }
}

// 13. MEMBERSHIPS (Gift / Extend / Activate / Revoke)
@Composable
fun AdminMembershipsScreen(
    managedUsers: List<AdminManagedUserRow>,
    subscriptions: List<UserSubscriptionRecord>,
    packages: List<DynamicSubscriptionPackage>,
    onManageMembership: (targetUid: String, action: String, pkgId: String, tierName: String, days: Int, bonusCoins: Int, subId: String, reason: String) -> Unit,
    onFeedback: (String) -> Unit
) {
    var targetUid by rememberSaveable { mutableStateOf("") }
    var tierName by rememberSaveable { mutableStateOf(packages.firstOrNull()?.name ?: "Gold") }
    var durationDays by rememberSaveable { mutableStateOf("7") }
    var bonusCoins by rememberSaveable { mutableStateOf("210") }
    var reason by rememberSaveable { mutableStateOf("Super Admin membership control") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AdminCard(borderColor = AdminGreenNeon.copy(alpha = 0.6f)) {
            Text("Grant / Extend / Revoke Membership", style = MaterialTheme.typography.titleLarge, color = AdminTextPrimary)
            AdminField(targetUid, { targetUid = it }, "Target Firebase UID", testTag = "admin_membership_uid_input")
            AdminField(tierName, { tierName = it }, "Membership Tier Name")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminField(durationDays, { durationDays = it }, "Duration Days", modifier = Modifier.weight(1f))
                AdminField(bonusCoins, { bonusCoins = it }, "Bonus LP Coins", modifier = Modifier.weight(1f))
            }
            AdminField(reason, { reason = it }, "Reason")
            val daysInt = durationDays.toIntOrNull() ?: 7
            val coinsInt = bonusCoins.toIntOrNull() ?: 0
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminNeonButton("Gift", enabled = targetUid.isNotBlank(), onClick = { onManageMembership(targetUid.trim(), "GIFT", "custom", tierName, daysInt, coinsInt, "", reason) }, modifier = Modifier.weight(1f))
                AdminNeonButton("Extend", enabled = targetUid.isNotBlank(), onClick = { onManageMembership(targetUid.trim(), "EXTEND", "custom", tierName, daysInt, coinsInt, "", reason) }, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdminOutlinedButton("Activate", enabled = targetUid.isNotBlank(), onClick = { onManageMembership(targetUid.trim(), "ACTIVATE", "custom", tierName, daysInt, coinsInt, "", reason) }, accentColor = AdminGreenNeon, textColor = AdminGreenNeon, modifier = Modifier.weight(1f))
                AdminNeonButton("Revoke All", isDanger = true, enabled = targetUid.isNotBlank(), onClick = { onManageMembership(targetUid.trim(), "REVOKE", "", "", 0, 0, "", reason) }, modifier = Modifier.weight(1f))
            }
        }

        AdminCard {
            Text("User Subscriptions (${subscriptions.size})", style = MaterialTheme.typography.titleMedium, color = AdminTextPrimary)
            subscriptions.take(25).forEach { sub ->
                val color = if (sub.status == "ACTIVE") AdminGreenNeon else AdminRedNeon
                AdminCard(borderColor = color.copy(alpha = 0.55f)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${sub.tierName} • +${sub.lovePointsGranted} LP", style = MaterialTheme.typography.titleSmall, color = AdminTextPrimary)
                        AdminStatusBadge(sub.status, color)
                    }
                    CopyableFieldRow("User ID", sub.userId, onFeedback)
                    Text("Expires: ${formatAdminTimestamp(sub.expiresAtMillis)}", style = MaterialTheme.typography.labelSmall, color = AdminTextMuted)
                }
            }
        }
    }
}
