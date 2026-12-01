package com.example.security

import java.util.Locale

enum class SafetyLevel { LOW, MEDIUM, HIGH }

enum class ActionRisk { SMALL_FREE, MEDIUM_CONFIRM, MONEY_GATE, HARDLINE_BLOCKED }

data class PendingConfirmation(
    val id: String,
    val title: String,
    val readBackPrompt: String,
    val requiresMoneyGate: Boolean = false,
    val scamWarning: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val expiresAfterMs: Long = 60_000L, // Silence for 60 seconds means No
    val onConfirm: suspend () -> String
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        nowMs - createdAtMs >= expiresAfterMs

    fun remainingSeconds(nowMs: Long = System.currentTimeMillis()): Int =
        (((expiresAfterMs - (nowMs - createdAtMs)) / 1000L).toInt()).coerceAtLeast(0)
}

data class SafetyDecision(
    val allowed: Boolean,
    val risk: ActionRisk,
    val requiresConfirmation: Boolean,
    val reason: String,
    val scamWarning: String? = null
)

/**
 * Shared Safety Runner (ClosePaw + Sahayak + Axon + Eccles Agent).
 * Every brain (Gemini, BYOK, Offline, Accessibility, Script Replay) must pass through here.
 */
object SafetyRunner {

    // HARDLINE banking/finance package & keyword blocklist (no override)
    private val blockedBankingMarkers = listOf(
        "bank", "banking", "paypal", "venmo", "cashapp", "square",
        "easypaisa", "jazzcash", "sadapay", "nayapay", "raast",
        "hbl", "ubl", "meezan", "alfalah", "mcb", "askari",
        "chase", "wellsfargo", "bofa", "bankofamerica", "citi", "capitalone",
        "revolut", "wise", "monzo", "coinbase", "binance", "metamask",
        "gpay", "paytm", "phonepe", "stripe", "robinhood", "schwab"
    )

    private val moneyKeywords = listOf(
        "pay ", "payment", "transfer", "send money", "wire ", "buy ", "purchase",
        "checkout", "order ", "crypto", "bitcoin", "bank", "withdraw", "deposit",
        "rupees", "dollars", "usd", "pkr"
    )

    private val passwordKeywords = listOf(
        "password", "passcode", "pin code", "cvv", "secret key", "seed phrase", "recovery phrase"
    )

    // Sahayak code-level money gate: true ONLY if the immediately previous owner answer was "yes",
    // automatically expires after ANY other action or 60 seconds.
    @Volatile
    private var moneyGateArmed: Boolean = false

    @Volatile
    private var moneyGateArmedAtMs: Long = 0L

    fun armMoneyGateFromYes() {
        moneyGateArmed = true
        moneyGateArmedAtMs = System.currentTimeMillis()
    }

    fun disarmMoneyGate() {
        moneyGateArmed = false
        moneyGateArmedAtMs = 0L
    }

    fun isMoneyGateCurrentlyArmed(): Boolean {
        if (!moneyGateArmed) return false
        if (System.currentTimeMillis() - moneyGateArmedAtMs > 60_000L) {
            disarmMoneyGate()
            return false
        }
        return true
    }

    fun isBankingPackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        val lower = packageName.lowercase(Locale.US)
        return blockedBankingMarkers.any { lower.contains(it) }
    }

    /**
     * Never speak OTPs / 4-8 digit verification codes aloud (Sahayak rule).
     */
    fun redactSensitiveForSpeech(rawText: String): String {
        var text = rawText
        // Redact digits near OTP / verification / code / pin keywords
        text = Regex(
            "(?i)\\b(otp|one[-\\s]?time|verification\\s+code|security\\s+code|passcode|pin|code)\\b([^\\n]{0,20}?)(\\b\\d{4,8}\\b)"
        ).replace(text) { m ->
            "${m.groupValues[1]}${m.groupValues[2]}[private code hidden]"
        }
        // Redact 12-19 digit card numbers
        text = Regex("\\b(?:\\d[ -]*?){13,19}\\b").replace(text, "[card number hidden]")
        return text
    }

    fun evaluateCommand(
        rawCommand: String,
        activePackage: String?,
        safetyLevel: SafetyLevel,
        isMessagingAction: Boolean = false,
        isUnsavedRecipient: Boolean = false,
        isPasswordFieldFocused: Boolean = false
    ): SafetyDecision {
        val lower = rawCommand.lowercase(Locale.US)

        // 1. HARDLINE: Banking app auto-pause / forever block (no override)
        if (isBankingPackage(activePackage) || blockedBankingMarkers.any { lower.contains("open $it") || lower.contains("tap $it") }) {
            disarmMoneyGate()
            return SafetyDecision(
                allowed = false,
                risk = ActionRisk.HARDLINE_BLOCKED,
                requiresConfirmation = false,
                reason = "Blocked. Banking and finance apps are protected forever."
            )
        }

        // 2. HARDLINE: Password refusal at action layer
        if (isPasswordFieldFocused || passwordKeywords.any { lower.contains(it) }) {
            disarmMoneyGate()
            return SafetyDecision(
                allowed = false,
                risk = ActionRisk.HARDLINE_BLOCKED,
                requiresConfirmation = false,
                reason = "Blocked. VoicePilot never enters or reads passwords."
            )
        }

        // 3. MONEY GATE (Sahayak + MobileAgent pre-action critic)
        if (moneyKeywords.any { lower.contains(it) }) {
            if (!isMoneyGateCurrentlyArmed()) {
                return SafetyDecision(
                    allowed = false,
                    risk = ActionRisk.MONEY_GATE,
                    requiresConfirmation = true,
                    reason = "Money action paused. Confirm Yes first."
                )
            }
        }

        // 4. Messaging / WhatsApp: ClosePaw rule — never auto-send; always read back before send!
        if (isMessagingAction) {
            val scamNote = if (isUnsavedRecipient) {
                "Warning: this number is not saved in your quick contacts."
            } else null
            return SafetyDecision(
                allowed = true,
                risk = ActionRisk.MEDIUM_CONFIRM,
                requiresConfirmation = true,
                reason = "Read back before sending.",
                scamWarning = scamNote
            )
        }

        // 5. High safety level confirms destructive or external actions
        if (safetyLevel == SafetyLevel.HIGH && (lower.contains("delete") || lower.contains("forget") || lower.contains("lock"))) {
            return SafetyDecision(
                allowed = true,
                risk = ActionRisk.MEDIUM_CONFIRM,
                requiresConfirmation = true,
                reason = "High safety mode asks before this action."
            )
        }

        // Any normal non-money action disarms the single-use money gate
        disarmMoneyGate()
        return SafetyDecision(
            allowed = true,
            risk = ActionRisk.SMALL_FREE,
            requiresConfirmation = false,
            reason = "Allowed."
        )
    }
}
