package dev.opencoach.mobile

import dev.opencoach.mobile.api.PlannedKind
import dev.opencoach.mobile.text.PlanText
import kotlin.test.Test
import kotlin.test.assertEquals

/** BL-206 design review: a session that is not basketball does not carry the basketball icon; it gets the general workout icon. */
class PlanChipGlyphTest {
    @Test
    fun `only a basketball session has the basketball glyph`() {
        assertEquals(PlanText.ChipGlyph.BASKETBALL, PlanText.chipGlyph(PlannedKind.BASKETBALL))
        for (kind in PlannedKind.entries - PlannedKind.BASKETBALL) {
            assertEquals(PlanText.ChipGlyph.WORKOUT, PlanText.chipGlyph(kind), kind.name)
        }
    }
}
