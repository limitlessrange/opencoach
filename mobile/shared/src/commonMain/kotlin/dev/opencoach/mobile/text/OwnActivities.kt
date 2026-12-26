package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.EnergyCategories
import dev.opencoach.mobile.api.EnergyOwnCategory
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy

/**
 * Instellingen › Energie, "Eigen activiteiten" (#94, p1-app-rulings): what the list shows in each state. Loading (nothing read yet) is the header
 * alone, with no count that would jump; none is the header with "0 van 5" and the add row; five is the rows, no add row and the limit sentence.
 */
data class OwnActivitiesModel(
    val header: String,
    /** Oldest first, as the server lists them. */
    val rows: List<EnergyOwnCategory>,
    /** The add row "Eigen activiteit toevoegen": only once the list is read, and not at the limit. */
    val showAdd: Boolean,
    /** `energy.own.limitHere` under the group. */
    val showLimit: Boolean,
) {
    companion object {
        fun of(cats: EnergyCategories?, lang: Lang): OwnActivitiesModel {
            val words = lang.energy
            val title = words["energy.own.listTitle"]
            if (cats == null) return OwnActivitiesModel(title, emptyList(), showAdd = false, showLimit = false)
            val full = cats.own.size >= cats.ownMax
            return OwnActivitiesModel(
                header = title + " · " + words.fill("energy.own.count", "n" to cats.own.size.toString()),
                rows = cats.own,
                showAdd = !full,
                showLimit = full,
            )
        }
    }
}
