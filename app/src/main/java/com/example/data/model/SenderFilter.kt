package com.example.data.model

data class SenderFilter(
    val id: String,
    val name: String,
    val category: String, // "Top MFS", "Payment Gateways", "Top Banks"
    val matchSenders: List<String>, // sender addresses to match from SMS
    val description: String,
    val defaultEnabled: Boolean = false
)

object PredefinedSenders {
    const val CATEGORY_MFS = "Top MFS"
    const val CATEGORY_GATEWAYS = "Payment Gateways"
    const val CATEGORY_BANKS = "Top Banks"

    val DEFAULT_ENABLED_IDS: Set<String> by lazy {
        ALL.map { it.id }.toSet()
    }

    val ALL: List<SenderFilter> = listOf(
        // Top MFS
        SenderFilter(
            id = "bKash",
            name = "bKash",
            category = CATEGORY_MFS,
            matchSenders = listOf("bKash", "16247"),
            description = "bKash mobile financial services",
            defaultEnabled = true
        ),
        SenderFilter(
            id = "Nagad",
            name = "NAGAD",
            category = CATEGORY_MFS,
            matchSenders = listOf("Nagad", "NAGAD", "16167"),
            description = "Nagad Post Office MFS",
            defaultEnabled = true
        ),
        SenderFilter(
            id = "16216",
            name = "16216",
            category = CATEGORY_MFS,
            matchSenders = listOf("16216", "ROCKET", "Rocket"),
            description = "DBBL Rocket mobile banking",
            defaultEnabled = true
        ),
        SenderFilter(
            id = "16269",
            name = "16269",
            category = CATEGORY_MFS,
            matchSenders = listOf("16269"),
            description = "Shortcode 16269 banking/MFS alerts",
            defaultEnabled = true
        ),
        SenderFilter(
            id = "upay",
            name = "Upay",
            category = CATEGORY_MFS,
            matchSenders = listOf("upay", "UPAY", "Upay", "16268"),
            description = "UCB Upay digital wallet",
            defaultEnabled = true
        ),
        SenderFilter(
            id = "Cellfin",
            name = "Cellfin",
            category = CATEGORY_MFS,
            matchSenders = listOf("Cellfin", "CELLFIN", "16259"),
            description = "Islami Bank Cellfin app",
            defaultEnabled = true
        ),
        SenderFilter(
            id = "tap",
            name = "Tap",
            category = CATEGORY_MFS,
            matchSenders = listOf("tap", "Tap", "TAP"),
            description = "Trust Axiata Pay",
            defaultEnabled = true
        ),
        SenderFilter(
            id = "Ipay",
            name = "Ipay",
            category = CATEGORY_MFS,
            matchSenders = listOf("Ipay", "iPay", "IPAY"),
            description = "iPay Systems digital wallet",
            defaultEnabled = true
        ),
        SenderFilter(
            id = "VF-Cash",
            name = "VF-Cash",
            category = CATEGORY_MFS,
            matchSenders = listOf("VF-Cash", "VFCash", "VF_CASH"),
            description = "VF-Cash mobile wallet",
            defaultEnabled = true
        ),
        SenderFilter(
            id = "mCash",
            name = "mCash",
            category = CATEGORY_MFS,
            matchSenders = listOf("mCash", "MCASH"),
            description = "Islami Bank mCash",
            defaultEnabled = false
        ),
        SenderFilter(
            id = "OK Wallet",
            name = "OK Wallet",
            category = CATEGORY_MFS,
            matchSenders = listOf("OK Wallet", "OKWallet", "OK_WALLET", "ONEBANK"),
            description = "ONE Bank OK Wallet",
            defaultEnabled = false
        ),

        // Payment Gateways
        SenderFilter(
            id = "TallyKhata",
            name = "TallyKhata",
            category = CATEGORY_GATEWAYS,
            matchSenders = listOf("TallyKhata", "TALLYKHATA"),
            description = "TallyKhata merchant wallet",
            defaultEnabled = false
        ),
        SenderFilter(
            id = "TallyPay",
            name = "TallyPay",
            category = CATEGORY_GATEWAYS,
            matchSenders = listOf("TallyPay", "TALLYPAY", "Tally Pay"),
            description = "TallyPay QR digital payments",
            defaultEnabled = false
        ),
        SenderFilter(
            id = "DGePAY",
            name = "DGePAY",
            category = CATEGORY_GATEWAYS,
            matchSenders = listOf("DGePAY", "DGEPAY"),
            description = "DGePAY payment gateway",
            defaultEnabled = false
        ),
        SenderFilter(
            id = "UddoktaPay",
            name = "UddoktaPay",
            category = CATEGORY_GATEWAYS,
            matchSenders = listOf("UddoktaPay", "UDDOKTAPAY"),
            description = "UddoktaPay payment gateway",
            defaultEnabled = false
        ),
        SenderFilter(
            id = "Pathao",
            name = "Pathao",
            category = CATEGORY_GATEWAYS,
            matchSenders = listOf("Pathao", "PATHAO"),
            description = "Pathao merchant & rider payment",
            defaultEnabled = false
        ),
        SenderFilter(
            id = "Pathao Pay",
            name = "PathaoPay",
            category = CATEGORY_GATEWAYS,
            matchSenders = listOf("Pathao Pay", "PathaoPay", "PATHAOPAY"),
            description = "Pathao Pay digital wallet",
            defaultEnabled = true
        ),

        // Top Banks
        SenderFilter(
            id = "BRACBANK",
            name = "BRAC BANK",
            category = CATEGORY_BANKS,
            matchSenders = listOf("BRACBANK", "BRAC BANK", "BracBank"),
            description = "BRAC Bank Limited alerts",
            defaultEnabled = true
        ),
        SenderFilter(
            id = "IBBL",
            name = "IBBL",
            category = CATEGORY_BANKS,
            matchSenders = listOf("IBBL"),
            description = "Islami Bank Bangladesh Limited",
            defaultEnabled = true
        ),
        SenderFilter(
            id = "IBBL Card",
            name = "IBBL Card",
            category = CATEGORY_BANKS,
            matchSenders = listOf("IBBL Card", "IBBLCARD", "IBBL_CARD"),
            description = "Islami Bank Card alerts",
            defaultEnabled = true
        ),
        SenderFilter(
            id = "IslamiBank",
            name = "IslamiBank",
            category = CATEGORY_BANKS,
            matchSenders = listOf("IslamiBank", "ISLAMIBANK", "Islami Bank"),
            description = "IslamiBank SMS alerts",
            defaultEnabled = true
        ),
        SenderFilter(
            id = "AB BANK PLC",
            name = "AB BANK PLC",
            category = CATEGORY_BANKS,
            matchSenders = listOf("AB BANK PLC", "ABBANKPLC"),
            description = "AB Bank PLC alerts",
            defaultEnabled = true
        ),
        SenderFilter(
            id = "PUBALI BANK",
            name = "PUBALI BANK",
            category = CATEGORY_BANKS,
            matchSenders = listOf("PUBALI BANK", "PubaliBank", "PUBALIBANK"),
            description = "Pubali Bank PLC alerts",
            defaultEnabled = true
        ),
        SenderFilter(
            id = "UCB",
            name = "UCB",
            category = CATEGORY_BANKS,
            matchSenders = listOf("UCB", "UCBL", "United Commercial Bank"),
            description = "United Commercial Bank PLC alerts",
            defaultEnabled = true
        ),
        SenderFilter(
            id = "Trust Bank",
            name = "Trust Bank",
            category = CATEGORY_BANKS,
            matchSenders = listOf("Trust Bank", "TrustBank", "TRUSTBANK"),
            description = "Trust Bank Limited alerts",
            defaultEnabled = false
        ),
        SenderFilter(
            id = "MidlandBank",
            name = "MidlandBank",
            category = CATEGORY_BANKS,
            matchSenders = listOf("MidlandBank", "Midland Bank", "MDB"),
            description = "Midland Bank Limited",
            defaultEnabled = false
        ),
        SenderFilter(
            id = "CITY BANK",
            name = "CITY BANK",
            category = CATEGORY_BANKS,
            matchSenders = listOf("CITY BANK", "CityBank", "CITYBANK", "Citytouch"),
            description = "The City Bank Limited",
            defaultEnabled = false
        ),
        SenderFilter(
            id = "DBBL",
            name = "DBBL",
            category = CATEGORY_BANKS,
            matchSenders = listOf("DBBL", "Dutch-Bangla"),
            description = "Dutch-Bangla Bank Limited",
            defaultEnabled = false
        ),
        SenderFilter(
            id = "EBL",
            name = "EBL",
            category = CATEGORY_BANKS,
            matchSenders = listOf("EBL", "EasternBank"),
            description = "Eastern Bank Limited",
            defaultEnabled = false
        ),
        SenderFilter(
            id = "BANK ASIA",
            name = "BANK ASIA",
            category = CATEGORY_BANKS,
            matchSenders = listOf("BANK ASIA", "BankAsia", "BANKASIA"),
            description = "Bank Asia Limited alerts",
            defaultEnabled = false
        ),
        SenderFilter(
            id = "AB BANK",
            name = "AB BANK",
            category = CATEGORY_BANKS,
            matchSenders = listOf("AB BANK", "ABBANK", "ABBank"),
            description = "AB Bank Limited alerts",
            defaultEnabled = false
        ),
        SenderFilter(
            id = "Prime Bank",
            name = "Prime Bank",
            category = CATEGORY_BANKS,
            matchSenders = listOf("Prime Bank", "PrimeBank", "PRIMEBANK"),
            description = "Prime Bank Limited alerts",
            defaultEnabled = false
        ),
        SenderFilter(
            id = "MTB",
            name = "MTB",
            category = CATEGORY_BANKS,
            matchSenders = listOf("MTB", "MutualTrust"),
            description = "Mutual Trust Bank Limited",
            defaultEnabled = false
        ),
        SenderFilter(
            id = "Dhaka Bank",
            name = "Dhaka Bank",
            category = CATEGORY_BANKS,
            matchSenders = listOf("Dhaka Bank", "DhakaBank", "DHAKABANK"),
            description = "Dhaka Bank Limited alerts",
            defaultEnabled = false
        ),
        SenderFilter(
            id = "NRB Bank",
            name = "NRB Bank",
            category = CATEGORY_BANKS,
            matchSenders = listOf("NRB Bank", "NRBBank", "NRBBANK"),
            description = "NRB Bank Limited alerts",
            defaultEnabled = false
        ),
        SenderFilter(
            id = "Sonali Bank",
            name = "Sonali Bank",
            category = CATEGORY_BANKS,
            matchSenders = listOf("Sonali Bank", "SonaliBank", "SONALIBANK", "Sonali"),
            description = "Sonali Bank Limited & NPSB alerts",
            defaultEnabled = false
        )
    )

    fun matchesSender(rawSender: String, enabledFilterIds: Set<String>): Boolean {
        val trimmed = rawSender.trim()
        val normalized = trimmed.lowercase()

        for (filter in ALL) {
            if (enabledFilterIds.contains(filter.id)) {
                if (filter.matchSenders.any { it.lowercase() == normalized } ||
                    filter.name.lowercase() == normalized ||
                    filter.id.lowercase() == normalized) {
                    return true
                }
            }
        }

        // Also check manually added custom senders (exact, digit-normalized phone suffix, or alphanumeric contains)
        val rawDigits = trimmed.filter { it.isDigit() }
        return enabledFilterIds.any { entry ->
            val custom = entry.trim().lowercase()
            if (custom.isBlank()) return@any false
            if (custom == normalized) return@any true

            val customDigits = custom.filter { it.isDigit() }
            if (customDigits.length >= 6 && rawDigits.length >= 6) {
                val cTail = if (customDigits.length > 10) customDigits.takeLast(10) else customDigits
                val rTail = if (rawDigits.length > 10) rawDigits.takeLast(10) else rawDigits
                if (cTail == rTail || rawDigits.endsWith(customDigits) || customDigits.endsWith(rawDigits)) {
                    return@any true
                }
            }

            // Alphanumeric sender ID match (e.g. "CityBank" matches "CITYBANK" or "CityBank-BD")
            custom.length >= 3 && (normalized.contains(custom) || custom.contains(normalized))
        }
    }
}
