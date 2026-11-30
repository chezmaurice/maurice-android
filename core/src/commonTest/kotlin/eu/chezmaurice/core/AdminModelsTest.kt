package eu.chezmaurice.core

import eu.chezmaurice.core.net.MauriceJson
import eu.chezmaurice.core.settings.AdminModels
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Settings → Models, the admin's: what `GET /api/admin/models` gives, and what the offer becomes. */
class AdminModelsTest {
    @Test fun theAdminsModelsAsTheServerGivesThem() {
        val models = MauriceJson.decodeFromString(AdminModels.serializer(), """
            {"members":[{"id":"u1","display_name":"Ana"},{"id":"u2","display_name":"Bo"}],
             "default_model":"a","recommended_model":"a",
             "models":[{"id":"a","name":"A","provider":"scaleway","is_default":true,"offered":false},
                       {"id":"b","name":"B","provider":"mistral","desc":"Fast","is_default":false,"offered":true},
                       {"id":"c","name":"C","provider":"mistral","is_default":false,"offered":false,"granted_to":["u2"]}]}
        """)
        assertEquals("a", models.current?.id)
        assertEquals("a", models.recommended?.id)
        assertEquals(listOf("b", "c"), models.others.map { it.id })
        assertEquals(listOf("b", "c"), models.offeredWith("c", true))
        assertEquals(emptyList(), models.offeredWith("b", false))
        assertNull(models.copy(recommendedModel = "gone").recommended)
    }
}
