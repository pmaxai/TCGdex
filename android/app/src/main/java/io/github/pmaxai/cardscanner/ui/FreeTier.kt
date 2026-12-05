package io.github.pmaxai.cardscanner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.pmaxai.cardscanner.account.AccountStatus
import io.github.pmaxai.cardscanner.shop.ShopTerms
import org.json.JSONObject
import kotlinx.coroutines.delay
import java.util.UUID

/**
 * The free version: a build that needs an account, without a running subscription (never
 * subscribed, ended, signed out, or the saved answer ran out offline). The Scanner only; prices are
 * revealed one card at a tap: a burst of 15, then one more every 3 minutes, up to 15 again (a card
 * revealed stays revealed for an hour); a collection of 50 different cards on this phone, moved into
 * the account's collection as soon as a plan with a collection runs.
 */
object Free {
    /** reveals in one go */
    const val BURST = 15
    /** one more reveal every … ms, up to the burst again */
    const val REFILL = 3 * 60 * 1000L
    const val MAX_CARDS = 50
    const val HOUR = 60 * 60 * 1000L

    /** "3 minutes" (the refill in words, for the hints) */
    val refillText: String get() {
        val s = (REFILL / 1000).toInt()
        return if (s % 60 != 0) "$s seconds" else if (s == 60) "minute" else "${s / 60} minutes"
    }

    /** 12 s → "0:12", 75 s → "1:15" (whole seconds, rounded up) */
    fun countdown(ms: Long): String {
        val s = ((ms.coerceAtLeast(0) + 999) / 1000).toInt()
        return String.format(java.util.Locale.ROOT, "%d:%02d", s / 60, s % 60)
    }
}

/** The reveals the free version has left: [left] counted at [stamp]; one more comes back every [Free.REFILL] after it. */
data class FreeBucket(val left: Int, val stamp: Long) {
    fun toJson(): JSONObject = JSONObject().put("left", left).put("stamp", stamp)
    companion object { fun of(o: JSONObject) = FreeBucket(o.getInt("left"), o.getLong("stamp")) }
}

/** A price revealed in the free version: which card, and when. */
data class FreeReveal(val cardId: String, val at: Long) {
    fun toJson(): JSONObject = JSONObject().put("card_id", cardId).put("at", at)
    companion object { fun of(o: JSONObject) = FreeReveal(o.getString("card_id"), o.getLong("at")) }
}

/** A copy (or several) in the free version's collection, kept on this phone. */
data class LocalItem(
    val id: String = UUID.randomUUID().toString(),
    val cardId: String,
    /** the shop's card_language and finish, as + Collection sends them to an account */
    val language: String,
    val finish: String,
    val condition: String,
    val quantity: Int,
    val purchaseCents: Long? = null,
    val note: String? = null,
    /** "Glurak-ex · 151 199/165" */
    val label: String,
    val added: Long = System.currentTimeMillis(),
    /** "PSA", "10" when graded */
    val gradingCompany: String? = null,
    val gradingGrade: String? = null,
) {
    /** "glurak-ex · 151 199/165 de holo nm" for the filter */
    val searchText: String = "$label $cardId $language ${ShopTerms.finishLabel(finish)} $condition".lowercase()

    fun toJson(): JSONObject = JSONObject().put("id", id).put("card_id", cardId).put("language", language).put("finish", finish)
        .put("condition", condition).put("quantity", quantity).put("purchase_price_cents", purchaseCents ?: JSONObject.NULL)
        .put("note", note ?: JSONObject.NULL).put("label", label).put("added", added)
        .put("grading_company", gradingCompany ?: JSONObject.NULL).put("grading_grade", gradingGrade ?: JSONObject.NULL)

    companion object {
        fun of(o: JSONObject) = LocalItem(o.getString("id"), o.getString("card_id"), o.optString("language"), o.optString("finish"),
            o.optString("condition"), o.optInt("quantity", 1),
            if (o.isNull("purchase_price_cents")) null else o.optLong("purchase_price_cents"),
            if (o.isNull("note")) null else o.optString("note"), o.optString("label"), o.optLong("added"),
            AccountStatus.str(o, "grading_company"), AccountStatus.str(o, "grading_grade"))
    }
}

/** this card's price may be shown (always with a subscription; a card revealed stays revealed for an hour) */
fun AccountUi.revealed(cardId: String, now: Long = System.currentTimeMillis()): Boolean =
    !isFree || reveals.any { it.cardId == cardId && it.at > now - Free.HOUR }

/** The reveals left at [now], and when the next one comes back (null: all 15 are there). */
fun AccountUi.bucketAt(now: Long): Pair<Int, Long?> {
    val b = freeBucket?.takeIf { it.left < Free.BURST } ?: return Free.BURST to null
    val stamp = minOf(b.stamp, now)                    // the clock went back: count from now
    val gained = ((now - stamp) / Free.REFILL).toInt()
    val left = minOf(Free.BURST, b.left + gained)
    if (left >= Free.BURST) return Free.BURST to null
    return left to stamp + (gained + 1) * Free.REFILL
}

/** prices that may be revealed now */
fun AccountUi.revealsLeft(now: Long = System.currentTimeMillis()): Int = bucketAt(now).first

/** when the next reveal comes back (null: all 15 are there) */
fun AccountUi.nextRevealAt(now: Long = System.currentTimeMillis()): Long? = bucketAt(now).second

/** "8 free reveals left · next in 2:12", "15 free reveals left", "No free reveals left · next in 0:04" */
fun AccountUi.revealsText(now: Long = System.currentTimeMillis()): String {
    val (left, next) = bucketAt(now)
    val head = when (left) { 0 -> "No free reveals left"; 1 -> "1 free reveal left"; else -> "$left free reveals left" }
    return head + (next?.let { " · next in " + Free.countdown(it - now) } ?: "")
}

/** different cards in the phone's collection (the limit counts these, not copies) */
val AccountUi.localCardCount: Int get() = localItems.map { it.cardId }.toSet().size

/** "In collection: 2 (2 × DE Holo NM)" for a card */
fun AccountUi.localLines(cardId: String): List<CollectionLine> =
    localItems.filter { it.cardId == cardId }.map { CollectionLine(it.language, it.finish, it.condition, it.quantity, null) }

/** A feature the free version shows but doesn't include. */
enum class LockedFeature(val title: String, val text: String) {
    SEARCH("Search needs a subscription", "Find any card by name, number or set, in any language, with its prices."),
    MODES("This mode needs a subscription", "YouTube Mode for recording your openings, and Webshop Mode for your shop."),
    TRADING("Carts and deals need a subscription", "Carts for buying, selling and trading at shows, with conditions, asking prices and your deal history."),
    MISSING("Missing cards need a subscription", "Keep a list of the cards you're looking for – the shop tells you when one comes in."),
    PHOTO("Scanning photos needs a subscription", "Recognise cards on photos from your gallery."),
    ALERT("Price alerts need a subscription", "The phone vibrates when a scanned card is worth at least your alert price."),
    SHARE("Sharing needs a subscription", "Send friends a link to your collection – they see your cards and what they're worth."),
    COLLECTION_FULL("The free collection is full", "The free version keeps ${Free.MAX_CARDS} different cards on this phone. With a subscription your collection has no limit, is saved in your account, and these cards move into it."),
    VALUES("Collection values need a subscription", "See what each card and your whole collection is worth."),
    PSA("PSA prices are an add-on", "What PSA 10, 9 and 8 copies of a card sold for on eBay – an add-on for Collector and Creator, monthly or yearly.");

    /** the way forward: the plans, or (an add-on) Settings › Price data & add-ons */
    val isAddon: Boolean get() = this == PSA
}

/** A locked feature's message: what it does, and the way to the plans. */
@Composable
fun LockedDialog(f: LockedFeature, onPlans: () -> Unit, onClose: () -> Unit) {
    AlertDialog(onDismissRequest = onClose, title = { Text(f.title) }, text = { Text(f.text) },
        confirmButton = { Button(onPlans) { Text(if (f.isAddon) "See the add-on" else "See the plans") } },
        dismissButton = { TextButton(onClose) { Text("Not now") } })
}

/** A page the free version shows locked. */
@Composable
fun LockedPage(f: LockedFeature, icon: String, onPlans: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(Ink).padding(28.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(icon, fontSize = 40.sp, color = Gold)
            Text(f.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 10.dp))
            Text(f.text, color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
            Button(onPlans, modifier = Modifier.padding(top = 16.dp)) { Text("See the plans") }
        }
    }
}

/**
 * In the free version, instead of a card's prices: reveal them (a burst of 15, then one every 3
 * minutes). The count and the countdown tick every second; the upgrade button comes the moment
 * the burst is used up.
 */
@Composable
fun RevealPrice(a: AccountUi, cardId: String, vm: ScannerViewModel) {
    // the free version's clock (tests set their own), read every second
    var now by remember { mutableLongStateOf(vm.account.now()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = vm.account.now() } }
    val left = a.revealsLeft(now)
    Column(Modifier.padding(top = 4.dp)) {
        if (left > 0) {
            Text("👁  Reveal the price", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.background(Gold, RoundedCornerShape(24.dp)).clickable { vm.account.reveal(cardId) }
                    .padding(horizontal = 18.dp, vertical = 10.dp))
            Text(a.revealsText(now), color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        } else {
            Text(a.revealsText(now), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text("✨  Upgrade – every price at once", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 6.dp).background(Gold, RoundedCornerShape(24.dp)).clickable { vm.showPlans() }
                    .padding(horizontal = 18.dp, vertical = 10.dp))
        }
    }
}

/** Settings › Account in the free version, above the sign-in or the plans: what Free includes and what a plan adds. */
@Composable
fun FreeNote(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Free version", color = Gold, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Line("✓", "Scanner: scan as many cards as you like; ${Free.BURST} free price reveals, then one more every ${Free.refillText}")
        Line("✓", "A collection of ${Free.MAX_CARDS} cards on this phone")
        Line("🔒", "Search, carts and deals, YouTube and Webshop Mode, missing cards, photo scans, price alerts and collection values come with a plan; PSA prices as an add-on")
        Text("Sign in and choose a plan for everything; your cards move into your account's collection.", color = Muted, fontSize = 12.sp,
            modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun Line(mark: String, text: String) = Row {
    Text(mark, color = Color.White, fontSize = 13.sp, modifier = Modifier.widthIn(min = 22.dp))
    Text(text, color = Color.White, fontSize = 13.sp)
}
