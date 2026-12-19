package com.example.sahulat.assist

import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.accessibility.ScreenNode
import com.example.sahulat.accessibility.ScreenSnapshot
import com.example.sahulat.guidance.GuidanceTarget
import com.example.sahulat.guidance.ResolvedTarget
import com.example.sahulat.guidance.idSuffix
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

internal enum class EvidenceRole { HEADING, TEXT, BUTTON, FIELD, TOGGLE }

internal enum class ScreenTopic(vararg val labels: String) {
    BACK("back", "واپس"),
    CLOSE("close", "بند کریں"),
    CONTINUE("continue", "next", "آگے", "جاری رکھیں"),
    DONE("done", "مکمل"),
    SEARCH("search", "find", "تلاش"),
    SETTINGS("settings", "app settings", "سیٹنگز", "ترتیبات"),
    SUPPORT("support", "help", "مدد", "سپورٹ"),
    LANGUAGE("language", "زبان", "zaban"),
    APPEARANCE("appearance", "ظاہری شکل"),
    LIGHT_THEME("light", "light theme", "روشن"),
    DARK_THEME("dark", "dark theme", "گہرا"),
    SYSTEM_THEME("system default", "follow system"),
    PAYMENT("payment", "payment method", "ادائیگی"),
    DISPLAYED_FARE("fare", "price", "کرایہ", "kiraya"),
    RECEIPT("receipt", "رسید", "raseed"),
    NOTIFICATIONS("notifications", "اطلاعات"),
    PICKUP("from", "pickup", "pickup time", "پک اپ"),
    DESTINATION("to", "destination", "منزل"),
    MENU("menu", "مینو"),
    CANCEL("cancel", "cancel ride", "cancel the ride", "cancel request", "منسوخ کریں"),
    CANCEL_REASON("why do you want to cancel", "منسوخ کیوں کرنا چاہتے ہیں"),
    CANCEL_CONFIRM("cancel your request"),
    SKIP("skip"),
    CONTACT("contact driver", "driver", "call driver", "ڈرائیور سے رابطہ"),
    SHARE("share trip", "share ride", "سفر شیئر کریں"),
    OFFERS("offers", "driver offers", "choose a driver", "ڈرائیور کی پیشکشیں"),
    SEARCHING("searching for drivers", "looking for drivers", "searching further", "keep searching",
        "offering your fare", "waiting for responses", "ڈرائیور تلاش کیے جا رہے ہیں"),
    ASSIGNED("driver assigned", "driver selected", "ڈرائیور منتخب ہو گیا"),
    APPROACHING("driver is on the way", "driver on the way", "ڈرائیور راستے میں ہے"),
    ARRIVED("driver arrived", "driver has arrived", "ڈرائیور پہنچ گیا"),
    ACTIVE("trip in progress", "ride in progress", "سفر جاری ہے"),
    CANCELLED("ride cancelled", "trip cancelled", "ride canceled", "trip canceled", "سفر منسوخ"),
    COMPLETED("trip completed", "ride completed", "سفر مکمل"),
    NO_RESULTS("no results", "کوئی نتیجہ نہیں"),
    RATING("rate your ride", "rate your driver", "leave a rating", "rating"),
}

internal data class ScreenEvidenceItem(
    val id: String,
    val label: String,
    val role: EvidenceRole,
    val topic: ScreenTopic?,
    val enabled: Boolean,
    val selected: Boolean,
    val bounds: ScreenBounds?,
    val group: Int?,
    val repeated: Boolean,
    val value: Int? = null,
    val contentBounds: ScreenBounds? = null,
) {
    val canPoint get() = enabled && !repeated && bounds != null &&
        role in setOf(EvidenceRole.BUTTON, EvidenceRole.FIELD, EvidenceRole.TOGGLE)
}

internal data class ScreenEvidence(
    val windowId: Int,
    val observedAt: Long,
    val identity: String,
    val items: List<ScreenEvidenceItem>,
) {
    val shareable get() = items.filter {
        it.topic != null && it.topic !in setOf(ScreenTopic.CANCEL_REASON, ScreenTopic.CANCEL_CONFIRM, ScreenTopic.SKIP, ScreenTopic.RATING)
    }

    fun targetFrom(previous: ScreenEvidence, id: String, now: Long): ResolvedTarget? {
        if (windowId != previous.windowId || identity != previous.identity || now - observedAt !in 0..3_000) return null
        val item = items.singleOrNull { it.id == id && it.canPoint } ?: return null
        return ResolvedTarget(GuidanceTarget.SCREEN_CONTROL, requireNotNull(item.bounds), false, screenKey = item.id)
    }
}

internal object ScreenEvidenceReader {
    private val salt = UUID.randomUUID().toString()
    private val space = Regex("""[\s\u00a0]+""")
    private val privateNode = Regex("""address|contact_name|driver_name|participant_name|phone|plate|registration|email|avatar|message|chat|account|password""")
    private val privateLabel = Regex("""https?://|www\.|@|(?:\p{Nd}[\s()+.-]*){5,}|\b[A-Z]{2,4}[- ]\d{2,4}\b|[{}<>]""")
    private val pickupEstimate = Regex("""(?i)^(?:pickup (?:in|eta:?\s*)|arrives in)\s*(\d{1,3})\s*(?:min|minutes?)\.?$""")
    private val driverArrival = Regex("""^(?:your )?driver is arriving in\s*[~≈]?\s*(\d{1,3})\s*(?:min|minutes?)$""")
    private val rupeeFare = Regex("""(?i)^(?:fare\s*:?\s*)?(?:pkr|rs\.?)\s*(\d{1,6})$""")
    private val aliases = ScreenTopic.entries.flatMap { topic -> topic.labels.map { normal(it) to topic } }.toMap()

    fun read(snapshot: ScreenSnapshot, viewport: ScreenBounds): ScreenEvidence {
        val area = snapshot.windowBounds.intersect(viewport)
        val nodes = snapshot.nodes
        val candidates = mutableListOf<ScreenEvidenceItem>()
        val groups = mutableMapOf<Int, Int>()
        val seen = mutableSetOf<Pair<String, ScreenBounds>>()
        if (area != null) nodes.forEachIndexed { index, node ->
            if (!node.isVisibleToUser || node.bounds.intersect(area) == null) return@forEachIndexed
            val label = sequenceOf(node.contentDescription, node.hint, node.text.takeUnless { node.isEditable })
                .filterNotNull().map(String::trim).firstOrNull { it.isNotEmpty() && it.length <= 100 &&
                    mayShareQuery(it) && (!privateLabel.containsMatchIn(it) || rupeeFare.matches(it)) } ?: return@forEachIndexed
            val parents = generateSequence(node.parentIndex) { nodes.getOrNull(it)?.parentIndex }.take(48).toList()
            if ((listOf(index) + parents).any { privateNode.containsMatchIn(nodes[it].idSuffix()) }) return@forEachIndexed
            val name = normal(label)
            val estimate = pickupEstimate.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..180 }
            val arrival = driverArrival.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..180 }
            val fare = rupeeFare.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull()
            val topic = aliases[name] ?: ScreenTopic.APPROACHING.takeIf { arrival != null }
                ?: ScreenTopic.PICKUP.takeIf { estimate != null }
                ?: ScreenTopic.DISPLAYED_FARE.takeIf { fare != null }
            val control = (listOf(index) + parents).map(nodes::get).firstOrNull {
                it.isVisibleToUser && (it.isClickable || it.isEditable || it.checked != null) &&
                    it.bounds.width.toLong() * it.bounds.height < area.width.toLong() * area.height * .65
            }
            val role = when {
                control?.checked != null -> EvidenceRole.TOGGLE
                control?.isEditable == true -> EvidenceRole.FIELD
                control != null -> EvidenceRole.BUTTON
                node.idSuffix().contains("title") || node.idSuffix().contains("header") -> EvidenceRole.HEADING
                else -> EvidenceRole.TEXT
            }
            val bounds = control?.bounds?.intersect(area)?.takeIf {
                it.width >= 32 && it.height >= 32 && it.width * 2 >= control.bounds.width &&
                    it.height * 2 >= control.bounds.height
            }
            if (!seen.add(name to (bounds ?: node.bounds))) return@forEachIndexed
            val groupNode = parents.firstOrNull { nodes[it].idSuffix().let { id -> "card" in id || "item" in id || "cell" in id } }
            val group = groupNode?.let { groups.getOrPut(it) { groups.size + 1 } }
            val id = "e" + digest("${snapshot.windowId}|${control?.idSuffix()}|$name|$role|$group").take(12)
            candidates += ScreenEvidenceItem(id, label, role, topic, control?.isEnabled ?: node.isEnabled,
                control?.let { it.isSelected || it.checked == true } ?: node.isSelected, bounds, group, false,
                arrival ?: estimate ?: fare, node.bounds.intersect(area))
        }
        val repetitions = candidates.filter { it.role != EvidenceRole.TEXT && it.role != EvidenceRole.HEADING }
            .groupingBy { it.topic?.name ?: normal(it.label) }.eachCount()
        val items = candidates.sortedWith(compareByDescending<ScreenEvidenceItem> { it.topic != null }
            .thenBy { it.role == EvidenceRole.TEXT }).take(16).map {
            it.copy(repeated = (repetitions[it.topic?.name ?: normal(it.label)] ?: 0) > 1)
        }
        val identity = digest(items.joinToString("|") {
            "${it.id}:${it.enabled}:${it.selected}:${it.repeated}:${it.bounds != null}:${it.value}"
        })
        return ScreenEvidence(snapshot.windowId, snapshot.capturedAtElapsedMillis, identity, items)
    }

    fun normal(text: String) = text.lowercase(Locale.ROOT).replace(space, " ").trim().trimEnd('?', '.', '؟', ':', '۔')
    fun privateKey(text: String) = digest(text).take(20)
    private fun digest(text: String) = MessageDigest.getInstance("SHA-256")
        .digest((salt + text).toByteArray()).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
}
