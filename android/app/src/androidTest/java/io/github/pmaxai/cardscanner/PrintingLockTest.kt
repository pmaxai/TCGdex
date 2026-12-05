package io.github.pmaxai.cardscanner

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.pmaxai.cardscanner.data.CardInfo
import io.github.pmaxai.cardscanner.data.Printing
import io.github.pmaxai.cardscanner.shop.ShopTerms
import io.github.pmaxai.cardscanner.ui.Candidate
import io.github.pmaxai.cardscanner.ui.Confidence
import io.github.pmaxai.cardscanner.ui.ScannerViewModel
import io.github.pmaxai.cardscanner.ui.ShopPicture
import io.github.pmaxai.cardscanner.ui.Shown
import io.github.pmaxai.cardscanner.ui.defaultPrinting
import io.github.pmaxai.cardscanner.ui.versionIn
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A printing held for a second is kept for the next cards (every mode); Webshop Mode's language
 * switches the card to that version, and a card without a picture in the product's language gets
 * the English card's, marked symbolic.
 */
@RunWith(AndroidJUnit4::class)
class PrintingLockTest {
    private fun card(lang: String, image: Boolean) = CardInfo(id = "x1-4", lang = lang, name = "Card $lang", number = "4", setName = "Set",
        setTotal = 102, series = "S", rarity = "Rare", imageUrl = if (image) "https://assets.tcgdex.net/$lang/x/x1/4" else null, prices = null,
        printings = listOf(Printing(Printing.Kind.NORMAL, 1.0, null, null, null)), graded = emptyMap())

    private fun shown(v: CardInfo, en: CardInfo, all: List<CardInfo>) = Shown(group = "x1-4", version = v,
        english = en.takeIf { v.lang != "en" }, priceCard = en, printing = Printing.Kind.NORMAL, printingByUser = false, foil = null,
        confidence = Confidence.SURE, alternatives = emptyList(), languages = emptyList(), text = null, locked = false, fromPhoto = false,
        preview = null, serial = 1, versions = all)

    /** The shop gets the card's picture in the product's language; without one, the English card's, with a band saying it's symbolic. */
    @Test
    fun withoutAPictureInItsLanguageTheEnglishOneStandsIn() {
        val en = card("en", true); val de = card("de", true); val fr = card("fr", false)
        val all = listOf(en, de, fr)
        assertEquals(ShopPicture(de, "https://assets.tcgdex.net/de/x/x1/4/high.webp", null), shown(de, en, all).shopPicture("DE"))
        assertNull(shown(de, en, all).symbolicPictureNote)
        // no French picture: the English one, marked
        assertEquals(ShopPicture(en, "https://assets.tcgdex.net/en/x/x1/4/high.webp", "Symbolic picture – English print"),
            shown(fr, en, all).shopPicture("FR"))
        assertEquals("Symbolic picture – English print", shown(fr, en, all).symbolicPictureNote)
        // a product language the card isn't shown in: not its German picture, the English one, marked
        assertEquals(en, shown(de, en, all).shopPicture("IT")?.card)
        assertEquals("Symbolic picture – English print", shown(de, en, all).shopPicture("IT")?.band)
        // the version a language switches to
        assertEquals(de, versionIn(shown(en, en, all), "DE"))
        assertNull("none in Italian: the card stays", versionIn(shown(en, en, all), "IT"))
        assertNull("already", versionIn(shown(en, en, all), "EN"))
        assertEquals("Chinese", ShopTerms.englishName("zh-tw"))
    }

    private fun vm(): ScannerViewModel {
        val vm = TestVm.shared
        val end = System.currentTimeMillis() + 60_000
        while (vm.state.value.loading) { check(System.currentTimeMillis() < end) { "the card data didn't load" }; Thread.sleep(100) }
        return vm
    }

    private fun onMain(f: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(f)

    /** Held for a second, a printing is kept: every new card takes it when it has it; held again, it's let go. */
    @Test
    fun aHeldPrintingIsKeptForTheNextCards() {
        val vm = vm()
        val tried = runBlocking { listOf("pikachu", "bulbasaur", "eevee", "charizard", "snorlax").flatMap { vm.search(it) } }.take(120)
        val withReverse = mutableListOf<Candidate>()
        var without: Candidate? = null
        for (c in tried) {
            onMain { vm.lookUp(c) }
            val s = vm.state.value.shown ?: continue
            val kinds = s.priceCard.printings.map { it.kind }
            if (kinds.isEmpty()) continue
            if (Printing.Kind.REVERSE in kinds && s.printing != Printing.Kind.REVERSE) withReverse += c
            else if (Printing.Kind.REVERSE !in kinds && without == null) without = c
            if (withReverse.size >= 2 && without != null) break
        }
        assumeTrue("cards with and without a reverse holo in the data pack", withReverse.size >= 2 && without != null)
        try {
            onMain { vm.lookUp(withReverse[0]); vm.togglePrintingLock(Printing.Kind.REVERSE) }
            assertEquals(Printing.Kind.REVERSE, vm.state.value.printingLock)
            assertEquals("the shown card takes it at once", Printing.Kind.REVERSE, vm.state.value.shown?.printing)
            onMain { vm.lookUp(withReverse[1]) }
            assertEquals("the next card comes in it", Printing.Kind.REVERSE, vm.state.value.shown?.printing)
            assertTrue(vm.state.value.shown!!.printingByUser)
            onMain { vm.lookUp(without!!) }
            val plain = vm.state.value.shown!!
            assertEquals("a card without it: its usual printing", defaultPrinting(plain.priceCard), plain.printing)
            assertEquals("still kept", Printing.Kind.REVERSE, vm.state.value.printingLock)
            // a tap on another printing: this card only
            onMain { vm.lookUp(withReverse[1]); vm.choosePrinting(Printing.Kind.NORMAL) }
            assertEquals(Printing.Kind.NORMAL, vm.state.value.shown?.printing)
            assertEquals(Printing.Kind.REVERSE, vm.state.value.printingLock)
            // held again: let go
            onMain { vm.togglePrintingLock(Printing.Kind.REVERSE) }
            assertNull(vm.state.value.printingLock)
            onMain { vm.lookUp(withReverse[0]) }
            assertNotEquals("the next card in its usual printing again", Printing.Kind.REVERSE, vm.state.value.shown?.printing)
            // held on another printing: that one is kept instead
            onMain { vm.togglePrintingLock(Printing.Kind.REVERSE); vm.togglePrintingLock(Printing.Kind.NORMAL) }
            assertEquals(Printing.Kind.NORMAL, vm.state.value.printingLock)
        } finally {
            onMain { vm.state.value.printingLock?.let { vm.togglePrintingLock(it) }; vm.next() }
        }
    }

    /** Webshop Mode: the language switches the card to that version (name, set, picture); another version picked lets the language follow it. */
    @Test
    fun theLanguageSwitchesTheCard() {
        val vm = vm()
        val tried = runBlocking { listOf("pikachu", "charizard", "bulbasaur", "eevee").flatMap { vm.search(it) } }.filter { it.info.lang == "en" }.take(120)
        var found: Pair<CardInfo, CardInfo>? = null
        for (c in tried) {
            onMain { vm.lookUp(c) }
            val s = vm.state.value.shown ?: continue
            val de = s.versions.firstOrNull { it.id == s.version.id && it.lang == "de" }
            if (s.version.lang == "en" && de != null) { found = s.version to de; break }
        }
        assumeTrue("a card in English and German", found != null)
        val (en, de) = found!!
        try {
            onMain { vm.setShopLanguage("DE") }
            assertEquals("the card in German", "de", vm.state.value.shown?.version?.lang)
            assertEquals(de.name, vm.state.value.shown?.version?.name)
            assertEquals("DE", vm.state.value.shop.form.language)
            assertTrue(vm.state.value.shop.form.languageByUser)
            // another version picked (as in the Scanner): the product's language follows it
            onMain { vm.chooseShopVersion(en) }
            assertEquals("en", vm.state.value.shown?.version?.lang)
            assertTrue("the language follows the card again", !vm.state.value.shop.form.languageByUser)
            Log.i("PrintingLock", "language: ${de.name} (DE) ⇄ ${en.name} (EN)")
        } finally {
            onMain { vm.next() }
        }
    }
}
