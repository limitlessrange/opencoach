package dev.opencoach.core.chat

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.coach.ActionKind
import dev.opencoach.core.coach.ActionReplacement
import dev.opencoach.core.coach.FixedMealPayload
import dev.opencoach.core.coach.FoodLogPayload
import dev.opencoach.core.coach.ProfileChange
import dev.opencoach.core.coach.ProfilePayload
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelRequest
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.shared.ToolCall
import dev.opencoach.core.food.EstimatedItem
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.plan.Words
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.planner.FakeCoachActions
import dev.opencoach.core.planner.FakeReads
import dev.opencoach.core.planner.PlannerWorld
import dev.opencoach.core.planner.ZONE
import dev.opencoach.core.planner.day
import dev.opencoach.core.planner.instantAt
import dev.opencoach.core.planner.signals
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** ADR 0025 A14: the coach acts the way it talks (claim guard, food macros, fixed meal, opinion, replaced cards). Synthetic text only. */
class CoachTalkTest {
    private class Fixture(val model: FakeLanguageModel, val chat: CoachChatService, val actions: FakeCoachActions)

    private fun fixture(profile: CoachProfile = CoachProfile(), script: (ModelRequest, Int) -> ModelReply): Fixture {
        val model = FakeLanguageModel(script = script)
        val world = PlannerWorld(model = model)
        world.clock.now = instantAt(day(0), "08:00")
        world.sig.current = signals(today = day(0))
        world.enable(profile)
        val messages = FakeCoachMessages()
        val actions = FakeCoachActions()
        val store = FakeChatTurnStore(world.plans, world.profiles, messages, actions)
        return Fixture(model, CoachChatService(world.plans, world.profiles, messages, store, actions, world.contexts, world.sig, FakeReads(), world.models, world.clock, ZONE), actions)
    }

    private fun text(t: String) = ModelReply(t, emptyList(), ModelStop.END)

    private fun tool(name: String, args: String, id: String = "c-$name") = ModelReply(null, listOf(ToolCall(id, name, args)), ModelStop.TOOL_CALLS)

    private val kwark = """{"name":"Magere kwark","amount":300,"unit":"g","kcal":180,"proteinG":30,"carbsG":12,"fatG":1}"""

    // ------------------------------------------------------------------------------------------------ claim patterns (A14.1)

    @Test
    fun `claims in the present tense, the passive and the we form are recognised, in Dutch and English`() {
        listOf(
            "Ik sla meteen op dat je op dinsdag basketbalt.", "Ik sla dat voor je op.", "Ik noteer dat even.", "Ik zet het in je weekplan.",
            "Ik zet het klaar.", "Ik leg je voorkeur vast.", "Ik voeg het toe aan je eetschema.", "Ik werk je profiel bij.", "Ik pas je tijden aan.",
            "Ik registreer je ontbijt nu.", "Ik heb je wensen opgeslagen.", "Ik heb het genoteerd in je profielnotities!",
            "Je vaste basketbalavond op dinsdag staat ook genoteerd.", "Je wensen staan opgeslagen.", "Je notitie is opgeslagen.", "Je profiel is bijgewerkt.",
            "Het ontbijt is toegevoegd.", "Ik heb je notitie in je profiel bijgewerkt.", "We hebben je wensen opgeslagen.", "Hebben we dat al genoteerd?",
            "Dan slaan we dat op.", "We noteren het.", "We voegen het toe.",
            "I save that for you.", "I'm saving your wishes.", "I add it to your plan.", "I put it in your profile.", "I'm noting it down.",
            "Your wishes are saved.", "Your profile has been updated.", "It was noted.", "We have saved your wishes.", "We've noted it.", "We update your profile.",
            "I will say it: I saved it.",
        ).forEach { assertThat(ChatPrompts.claimsChange(it)).describedAs(it).isTrue() }
    }

    @Test
    fun `instructions to the person, questions, negations, data sentences and descriptions of a card are no claim`() {
        listOf(
            "Sla dit op in je eetschema.", "Tik om op te slaan.", "Tik op de kaart om het te bewaren.", "Zet het zelf in je plan als je wilt.",
            "Wil je dat ik het opsla?", "Zal ik het noteren?", "Shall I save it?", "Should I put it in your plan?",
            "Ik sla niets op zonder jouw tik.", "I cannot save anything myself.", "Ik kan niets noteren.",
            "Je gewicht is bijgewerkt door Garmin.", "Je gewicht is aangepast door Garmin.", "Your weight was updated by Garmin.", "That is added sugar.",
            "Ik heb een kaartje voor je gemaakt.", "Hier is een kaartje: tik erop.",
            "Dat klinkt goed, vertel eens meer.", "Ik zie dat je gisteren 8000 stappen deed.", "Ik denk dat dit een mooie dag wordt.",
        ).forEach { assertThat(ChatPrompts.claimsChange(it)).describedAs(it).isFalse() }
    }

    @Test
    fun `tier 1 is broad, passive data sentences may ask the corrective round but are never stripped nor refused in a note`() {
        listOf("Je ontbijt is gelogd.", "Your breakfast is logged.", "Je gewicht is aangepast.", "Je doel is ingesteld.", "Je ontbijt van gisteren staat genoteerd in je log.").forEach {
            assertThat(ChatPrompts.claimsChange(it)).describedAs("tier 1: $it").isTrue()
            assertThat(ChatPrompts.hasStrippableClaim(it)).describedAs("tier 2: $it").isFalse()
            assertThat(ChatPrompts.withoutClaims(it)).describedAs("stripped: $it").isEqualTo(it)
            assertThat(ChatPrompts.claimsInNote(it)).describedAs("note: $it").isFalse()
        }
        assertThat(ChatPrompts.claimsChange("Your resting HR was recorded at 48 bpm.")).isFalse()
    }

    @Test
    fun `tier 2 strips first person active claims, also after a negator that is not local`() {
        listOf(
            "Ik sla meteen op dat je op dinsdag basketbalt.", "Ik heb je wensen opgeslagen.", "Ik heb het genoteerd in je profielnotities!", "Ik heb je notitie in je profiel bijgewerkt.",
            "We hebben je wensen opgeslagen.", "Ik noteer het.", "Geen zorgen, ik noteer het.", "No problem, I save it now.", "Dan zet ik het in je weekplan.",
            "I've saved your wishes.", "We add it to your profile.", "Ik zet een kaartje klaar.",
        ).forEach {
            assertThat(ChatPrompts.hasStrippableClaim(it)).describedAs(it).isTrue()
            assertThat(ChatPrompts.withoutClaims(it)).describedAs("stripped: $it").isEmpty()
        }
    }

    @Test
    fun `tier 2 never strips these`() {
        listOf(
            "I have read that carbs are stored as glycogen.", "Ik heb gezien dat je je doel hebt aangepast.", "Ik zet dit in perspectief: je zit goed.",
            "If we add a snack, you reach your target.", "Hebben we dat al genoteerd?", "Je ontbijt van gisteren staat genoteerd in je log.",
            "Your resting HR was recorded at 48 bpm.", "Zal ik het noteren (en opslaan)?", "Heb ik dat al opgeslagen?\"", "Zodra je tikt, noteer ik het in je log.",
            "Ik heb niets opgeslagen.", "Ik sla je antwoord niet op.", "I noted that you slept badly.", "I cannot save it myself.",
        ).forEach {
            assertThat(ChatPrompts.hasStrippableClaim(it)).describedAs(it).isFalse()
            assertThat(ChatPrompts.withoutClaims(it)).describedAs("kept: $it").isEqualTo(it)
        }
    }

    @Test
    fun `the claim is one sentence scoped, only that sentence is removed and lines stay`() {
        val text = "Mooi ontbijt.\nIk noteer dat je elke dinsdag basketbalt. Je vaste avond staat genoteerd! Hoe laat begin je?"

        assertThat(ChatPrompts.withoutClaims(text)).isEqualTo("Mooi ontbijt.\nJe vaste avond staat genoteerd! Hoe laat begin je?")
        assertThat(ChatPrompts.withoutClaims("Ik heb het opgeslagen.")).isEmpty()
        assertThat(Words.chatNoClaim("nl")).matches { !ChatPrompts.claimsChange(it) }
        assertThat(Words.chatNoClaim("en")).matches { !ChatPrompts.claimsChange(it) }
    }

    @Test
    fun `a reply that describes a prepared card is not touched when a card exists`() {
        val f = fixture { _, n -> if (n == 1) tool("log_food", """{"slot":"BREAKFAST","items":[$kwark]}""") else text("Ik heb een kaartje klaargezet. Sla het op met een tik.") }

        val turn = f.chat.send(TEST_USER, "ontbijt: 300 g kwark", null)

        assertThat(f.model.requests).hasSize(2)
        assertThat(turn.reply.text).isEqualTo("Ik heb een kaartje klaargezet. Sla het op met een tik.")
    }

    @Test
    fun `a present tense claim without a card gets the corrective round`() {
        val f = fixture { _, n -> if (n == 1) text("Ik sla meteen op dat je op dinsdag basketbalt.") else text("Zal ik er een kaart van maken?") }

        val turn = f.chat.send(TEST_USER, "ik basketbal op dinsdag", null)

        assertThat(f.model.requests).hasSize(2)
        assertThat(turn.reply.text).isEqualTo("Zal ik er een kaart van maken?")
    }

    // ------------------------------------------------------------------------------------------------ food (A14.2)

    @Test
    fun `log_food without macros on an item above zero kcal is refused with a clear error and the model retries`() {
        val f = fixture { _, n ->
            when (n) {
                1 -> tool("log_food", """{"slot":"BREAKFAST","items":[{"name":"Magere kwark","amount":300,"unit":"g","kcal":180},{"name":"Zwarte koffie","amount":200,"unit":"ml","kcal":2}]}""")
                2 -> tool("log_food", """{"slot":"BREAKFAST","items":[$kwark,{"name":"Zwarte koffie","amount":200,"unit":"ml","kcal":2}]}""")
                else -> text("Dat is een stevige start, zeker met die eiwitten.")
            }
        }

        val turn = f.chat.send(TEST_USER, "ik at 300 g kwark en een zwarte koffie", null)

        val first = f.model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>().single()
        assertThat(first.isError).isTrue()
        assertThat(first.json).contains("MACROS_REQUIRED").contains("Magere kwark").doesNotContain("Zwarte koffie")
        val payload = f.actions.of(TEST_USER).single().payload as FoodLogPayload
        assertThat(payload.items.map { it.name }).containsExactly("Magere kwark", "Zwarte koffie")
        assertThat(payload.items.first().proteinG).isEqualTo(30.0)
        assertThat(payload.items.last().proteinG).describedAs("a 2 kcal drink may go without macros").isNull()
        assertThat(turn.extras.actions.map { it.kind }).containsExactly("FOOD_LOG")
    }

    @Test
    fun `after the second MACROS_REQUIRED in a turn log_food accepts kcal only so the person still gets a card`() {
        val bare = """{"slot":"BREAKFAST","items":[{"name":"Magere kwark","amount":300,"unit":"g","kcal":180}]}"""
        val f = fixture { _, n -> if (n <= 3) tool("log_food", bare, "c$n") else text("Ik heb een kaartje klaargezet, de macros zijn nog niet bekend.") }

        val turn = f.chat.send(TEST_USER, "ik at 300 g kwark", null)

        val results = f.model.requests.last().messages.filterIsInstance<ModelMessage.ToolResult>()
        assertThat(results.map { it.isError }).containsExactly(true, true, false)
        val payload = f.actions.of(TEST_USER).single().payload as FoodLogPayload
        assertThat(payload.items.single()).matches { it.kcal == 180.0 && it.proteinG == null && it.carbsG == null && it.fatG == null }
        assertThat(turn.extras.actions.map { it.kind }).containsExactly("FOOD_LOG")
    }

    @Test
    fun `log_food with one macro missing, or macros that do not match kcal, is no card`() {
        val f = fixture { _, n ->
            if (n == 1) {
                ModelReply(
                    null,
                    listOf(
                        ToolCall("a", "log_food", """{"slot":"LUNCH","items":[{"name":"Brood","amount":1,"unit":"serving","kcal":200,"proteinG":8,"carbsG":30}]}"""),
                        ToolCall("b", "log_food", """{"slot":"LUNCH","items":[{"name":"Brood","amount":1,"unit":"serving","kcal":200,"proteinG":80,"carbsG":80,"fatG":80}]}"""),
                    ),
                    ModelStop.TOOL_CALLS,
                )
            } else {
                text("Zeg maar wat het precies was.")
            }
        }

        f.chat.send(TEST_USER, "brood", null)

        val results = f.model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>()
        assertThat(results.map { it.isError }).containsExactly(true, true)
        assertThat(results.first().json).contains("MACROS_REQUIRED")
        assertThat(f.actions.rows).isEmpty()
    }

    @Test
    fun `the log_food tool says macros are required and the prompt tells the coach to log described food in the same turn`() {
        val spec = ChatTools.SPECS.single { it.name == "log_food" }
        assertThat(spec.description).contains("REQUIRED").contains("proteinG")
        val f = fixture { _, _ -> text("Hallo.") }

        f.chat.send(TEST_USER, "hoi", null)

        val system = f.model.requests.single().system
        assertThat(system).contains(ChatPrompts.FOOD_RULE).contains(ChatPrompts.CLAIM_RULE).contains(ChatPrompts.NO_REPEAT_RULE)
        assertThat(ChatPrompts.FOOD_RULE).contains("in that same turn").contains("never update_profile").contains("ask once, or log it black")
    }

    @Test
    fun `the prompt asks for micros on logged food and tells the coach where the app shows them, that it cannot see them and not to guess (ADR 0041 V16)`() {
        val f = fixture { _, _ -> text("Hallo.") }

        f.chat.send(TEST_USER, "waarom staan de vitamines niet bij het ontbijt", null)

        assertThat(f.model.requests.single().system).contains(ChatPrompts.MICROS_RULE)
        assertThat(ChatPrompts.MICROS_RULE).contains("every log_food and set_fixed_meal item also its micros").contains("make it again: read a recent day").contains("never per meal").contains("You cannot see which items have them")
            .contains("never guess the cause").contains("It is not a setting")
            .contains("fillsToday true").contains("The meal itself must not change").contains("never remove or log anything for it").contains("Other days and other logged food cannot get them afterwards")
    }

    @Test
    fun `the prompt allows a removal only when it is asked for, and one language per answer (ADR 0025 A26)`() {
        val f = fixture { _, _ -> text("Hallo.") }

        f.chat.send(TEST_USER, "kun je het ontbijt van vandaag aanpassen", null)

        val request = f.model.requests.single()
        assertThat(request.system).contains(ChatPrompts.DELETE_RULE).contains("Every word of your answer is in Dutch, also an apology")
        assertThat(ChatPrompts.DELETE_RULE).contains("only when the person clearly asks to remove").contains("\"aanpassen\"").contains("ask.")
        assertThat(request.tools.single { it.name == "delete_food" }.description).contains("Only when the person clearly asks to remove")
    }

    // ------------------------------------------------------------------------------------------------ habit (A14.3)

    @Test
    fun `a recurring meal is a FIXED_MEAL card through set_fixed_meal, which is offered with its rule`() {
        val f = fixture { _, n ->
            if (n == 1) {
                tool("set_fixed_meal", """{"slot":"BREAKFAST","name":"Kwark met banaan","items":[$kwark]}""")
            } else {
                text("Ik heb een kaartje klaargezet: tik erop en het staat in je weekplan.")
            }
        }

        val turn = f.chat.send(TEST_USER, "dit eet ik eigenlijk iedere ochtend, kun je dat in het weekplan zetten?", null)

        assertThat(f.model.requests.first().tools.map { it.name }).contains("set_fixed_meal")
        assertThat(f.model.requests.first().system).contains(ChatPrompts.HABIT_RULE)
        assertThat(ChatPrompts.HABIT_RULE).contains("Never say that you cannot put a meal in the plan")
        assertThat(f.actions.of(TEST_USER).single().payload).isInstanceOf(FixedMealPayload::class.java)
        assertThat(turn.extras.actions.map { it.kind }).containsExactly("FIXED_MEAL")
    }

    // ------------------------------------------------------------------------------------------------ journal guidance and tips (A25)

    @Test
    fun `the chat prompt guides the journal with every item and asks for one concrete tip from the person's own data`() {
        val f = fixture { _, _ -> text("Hallo.") }

        f.chat.send(TEST_USER, "moet er nog iets in het dagboek van gisteren?", null)

        val system = f.model.requests.single().system
        assertThat(system).contains(ChatPrompts.JOURNAL_RULE).contains(ChatPrompts.TIP_RULE)
        assertThat(ChatPrompts.JOURNAL_RULE).contains(*JournalItem.entries.map { it.name }.toTypedArray())
        assertThat(ChatPrompts.JOURNAL_RULE).contains("never answer that there is no button").contains("log_food").contains("LATE_MEAL")
            .contains("read get_journal and get_food_day")
        assertThat(ChatPrompts.TIP_RULE).contains("ONE concrete tip").contains("of we laten het hierbij")
    }

    // ------------------------------------------------------------------------------------------------ opinion (A14.5)

    @Test
    fun `an opinion question answered with only a pointer gets one more round with the fixed instruction`() {
        val f = fixture { _, n -> if (n == 1) text("Bekijk je eetschema hieronder:") else text("Je eet veel eiwit, maar weinig groente. Voeg bij het avondeten een portie toe.") }

        val turn = f.chat.send(TEST_USER, "Kijk eens naar mijn eten tot nu toe. Wat denk je ervan?", null)

        assertThat(f.model.requests).hasSize(2)
        assertThat(f.model.requests[1].messages.takeLast(2)).containsExactly(ModelMessage.Assistant("Bekijk je eetschema hieronder:"), ModelMessage.User(ChatPrompts.OPINION_CORRECTION))
        assertThat(turn.reply.text).startsWith("Je eet veel eiwit")
    }

    @Test
    fun `when the model fails during the opinion correction the person sees the first answer and the turn does not fail`() {
        for (failure in listOf<dev.opencoach.core.shared.ModelException>(
            dev.opencoach.core.shared.ModelException.Unavailable("down"), dev.opencoach.core.shared.ModelException.Busy("busy"),
        )) {
            val f = fixture { _, n -> if (n == 1) text("Bekijk je eetschema hieronder:") else throw failure }

            val turn = f.chat.send(TEST_USER, "Wat denk je ervan?", null)

            assertThat(f.model.requests).hasSize(2)
            assertThat(turn.reply.text).describedAs(failure.javaClass.simpleName).isEqualTo("Bekijk je eetschema hieronder:")
        }
    }

    @Test
    fun `a pointer is fine when no opinion was asked, and a real opinion is never corrected`() {
        val pointer = fixture { _, _ -> text("Bekijk je eetschema hieronder:") }
        pointer.chat.send(TEST_USER, "Laat mijn eetschema zien", null)
        assertThat(pointer.model.requests).hasSize(1)

        val opinion = fixture { _, _ -> text("Dat is een prima dag: genoeg eiwit, iets te weinig groente, en je zit op schema met je kcal.") }
        opinion.chat.send(TEST_USER, "Wat denk je van mijn eten?", null)
        assertThat(opinion.model.requests).hasSize(1)
    }

    @Test
    fun `the pointer and opinion words are recognised`() {
        listOf("Bekijk je eetschema hieronder:", "Hier is je overzicht:", "Kijk hieronder.", "See below.", "Look at your plan below").forEach {
            assertThat(ChatPrompts.isOnlyPointer(it)).describedAs(it).isTrue()
        }
        listOf("Je at genoeg eiwit vandaag, maar weinig groente; kijk hieronder voor de details van de dag en wat je kunt doen.", "Dat ziet er goed uit.").forEach {
            assertThat(ChatPrompts.isOnlyPointer(it)).describedAs(it).isFalse()
        }
        listOf("Wat denk je ervan?", "wat is je mening", "Wat vind je van mijn week?", "What do you think?", "What's your take").forEach {
            assertThat(ChatPrompts.asksOpinion(it)).describedAs(it).isTrue()
        }
        assertThat(ChatPrompts.asksOpinion("Wat at ik gisteren?")).isFalse()
    }

    // ------------------------------------------------------------------------------------------------ replaced cards (A14.6 b)

    private val item = EstimatedItem("Kwark", 150.0, FoodUnit.GRAM, 90.0, 15.0, 6.0, 0.5)
    private val d = LocalDate.parse("2026-12-01")

    @Test
    fun `a FOOD_LOG card replaces an older card of the same date, slot and a shared item name only`() {
        val older = FoodLogPayload(d, FoodSlot.BREAKFAST, listOf(item), 0)
        val eggs = FoodLogPayload(d, FoodSlot.BREAKFAST, listOf(item.copy(name = "Eieren")), 0)
        val toast = FoodLogPayload(d, FoodSlot.BREAKFAST, listOf(item.copy(name = "Toast")), 0)

        assertThat(ActionReplacement.replaced(eggs, listOf(toast))).describedAs("eggs, then also toast: both stay OPEN").isFalse()
        assertThat(ActionReplacement.replaced(eggs, listOf(FoodLogPayload(d, FoodSlot.BREAKFAST, listOf(item.copy(name = " EIEREN "), item.copy(name = "Toast")), 0)))).describedAs("a correction").isTrue()

        assertThat(ActionReplacement.replaced(older, listOf(FoodLogPayload(d, FoodSlot.BREAKFAST, listOf(item), 0)))).isTrue()
        assertThat(ActionReplacement.replaced(older, listOf(FoodLogPayload(d, FoodSlot.LUNCH, listOf(item), 0)))).isFalse()
        assertThat(ActionReplacement.replaced(older, listOf(FoodLogPayload(d.minusDays(1), FoodSlot.BREAKFAST, listOf(item), 0)))).isFalse()
        assertThat(ActionReplacement.replaced(older, listOf(FixedMealPayload(dev.opencoach.core.plan.MealSlot.BREAKFAST, "x", java.time.DayOfWeek.entries, listOf(item))))).isFalse()
    }

    @Test
    fun `a PROFILE card is replaced when all its fields are set again, a card with another field stays`() {
        val older = ProfilePayload(listOf(ProfileChange("mealsPerDay", 3)))
        val both = ProfilePayload(listOf(ProfileChange("mealsPerDay", 3), ProfileChange("notes", "x")))

        assertThat(ActionReplacement.replaced(older, listOf(ProfilePayload(listOf(ProfileChange("mealsPerDay", 4)))))).isTrue()
        assertThat(ActionReplacement.replaced(both, listOf(ProfilePayload(listOf(ProfileChange("mealsPerDay", 4)))))).describedAs("notes would be lost").isFalse()
        assertThat(ActionReplacement.replaced(older, listOf(ProfilePayload(listOf(ProfileChange("notes", "y")))))).isFalse()
        assertThat(ActionKind.entries.filter { it in ActionReplacement.KINDS }).containsExactly(ActionKind.FOOD_LOG, ActionKind.PROFILE)
    }
}
