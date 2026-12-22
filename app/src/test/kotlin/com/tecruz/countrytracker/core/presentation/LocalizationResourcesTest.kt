package com.tecruz.countrytracker.core.presentation

import android.content.Context
import android.content.res.Configuration
import com.tecruz.countrytracker.R
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
class LocalizationResourcesTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val portuguese = Locale.forLanguageTag("pt-PT")

    @After
    fun tearDown() {
        try {
            org.koin.core.context.stopKoin()
        } catch (_: IllegalStateException) {
            // Koin was not started by this test.
        }
    }

    private fun portugueseContext(): Context {
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocale(portuguese)
        return context.createConfigurationContext(configuration)
    }

    @Test
    fun `every string resource has a non-empty Portuguese translation`() {
        val pt = portugueseContext()
        val missing = mutableListOf<String>()

        stringResourceIds().forEach { (name, id) ->
            if (pt.getString(id).isBlank()) missing += name
        }

        assertTrue("Missing Portuguese strings: $missing", missing.isEmpty())
    }

    @Test
    fun `string format argument counts match between English and Portuguese`() {
        val pt = portugueseContext()
        val mismatched = mutableListOf<String>()

        stringResourceIds().forEach { (name, id) ->
            val englishArgs = formatArgumentCount(context.getString(id))
            val portugueseArgs = formatArgumentCount(pt.getString(id))
            if (englishArgs != portugueseArgs) {
                mismatched += "$name ($englishArgs != $portugueseArgs)"
            }
        }

        assertTrue("Mismatched format arguments: $mismatched", mismatched.isEmpty())
    }

    @Test
    fun `plurals provide singular and plural forms in both locales`() {
        val pt = portugueseContext()

        pluralResourceIds().forEach { (name, id) ->
            listOf(1, 2, 5).forEach { quantity ->
                assertTrue(
                    "$name/$quantity missing in English",
                    context.resources.getQuantityString(id, quantity, quantity).isNotBlank(),
                )
                assertTrue(
                    "$name/$quantity missing in Portuguese",
                    pt.resources.getQuantityString(id, quantity, quantity).isNotBlank(),
                )
            }
        }
    }

    @Test
    fun `Portuguese XML defines every English key with matching placeholders`() {
        val english = parseResourceXml("values")
        val portuguese = parseResourceXml("values-pt-rPT")

        val missing = english.keys - portuguese.keys
        assertTrue("Missing Portuguese resources: $missing", missing.isEmpty())

        val extra = portuguese.keys - english.keys
        assertTrue(
            "Unexpected Portuguese resources: ${extra.filterNot { it.endsWith("/many") }}",
            extra.all { it.endsWith("/many") },
        )

        val mismatched = english.keys.intersect(portuguese.keys).filter { key ->
            formatPlaceholders(english.getValue(key)) != formatPlaceholders(portuguese.getValue(key))
        }
        assertTrue("Mismatched format placeholders: $mismatched", mismatched.isEmpty())
    }

    @Test
    fun `representative territory names are translated`() {
        val overrides = mapOf("XK" to context.getString(R.string.country_name_xk))

        assertEquals("Japão", CountryLocalization.displayName("JP", "Japan", portuguese, overrides))
        assertEquals("Suíça", CountryLocalization.displayName("CH", "Switzerland", portuguese, overrides))
        assertEquals("Brasil", CountryLocalization.displayName("BR", "Brazil", portuguese, overrides))
        assertEquals("Guiné-Bissau", CountryLocalization.displayName("GW", "Guinea-Bissau", portuguese, overrides))
    }

    @Test
    fun `key navigation and filter labels are translated`() {
        val pt = portugueseContext()

        assertEquals("Países", pt.getString(R.string.tab_countries))
        assertEquals("Todos", pt.getString(R.string.region_all))
        assertEquals("Europa", pt.getString(R.string.region_europe))
        assertEquals("América do Norte", pt.getString(R.string.region_north_america))
        assertEquals("Guardar", pt.getString(R.string.save))
        assertEquals("Cancelar", pt.getString(R.string.cancel))
        assertEquals("Voltar", pt.getString(R.string.content_desc_back))
        assertEquals("Pesquisar países…", pt.getString(R.string.search_placeholder))
    }

    @Test
    fun `rating and map plurals use correct singular and plural forms`() {
        val pt = portugueseContext()

        assertEquals(
            "Avaliar com 1 estrela",
            pt.resources.getQuantityString(R.plurals.rating_action, 1, 1),
        )
        assertEquals(
            "Avaliar com 5 estrelas",
            pt.resources.getQuantityString(R.plurals.rating_action, 5, 5),
        )
        assertEquals(
            "Rate 1 star",
            context.resources.getQuantityString(R.plurals.rating_action, 1, 1),
        )
        assertEquals(
            "Rate 5 stars",
            context.resources.getQuantityString(R.plurals.rating_action, 5, 5),
        )
        assertEquals(
            "Mapa-múndi com 1 país visitado",
            pt.resources.getQuantityString(R.plurals.map_description_visited, 1, 1),
        )
        assertEquals(
            "Mapa-múndi com 2 países visitados",
            pt.resources.getQuantityString(R.plurals.map_description_visited, 2, 2),
        )
    }

    @Test
    fun `notes character count stays plural for a single character against the fixed limit`() {
        val pt = portugueseContext()

        // The noun refers to the fixed maximum (500), not the current length (1), so the
        // description must not select a singular form from the current count.
        assertEquals(
            "1 of 500 characters used",
            context.getString(R.string.notes_character_count_description, 1, 500),
        )
        assertEquals(
            "1 de 500 caracteres utilizados",
            pt.getString(R.string.notes_character_count_description, 1, 500),
        )
    }

    @Test
    fun `travel transfer strings and plurals are translated`() {
        val pt = portugueseContext()

        assertEquals("Mais opções", pt.getString(R.string.transfer_more_options))
        assertEquals("Exportar registos de viagem", pt.getString(R.string.transfer_export))
        assertEquals("Importar registos de viagem", pt.getString(R.string.transfer_import))
        assertEquals("Combinar", pt.getString(R.string.transfer_mode_merge))
        assertEquals("Substituir", pt.getString(R.string.transfer_mode_replace))
        assertEquals(
            "2 registos no ficheiro",
            pt.resources.getQuantityString(R.plurals.transfer_records_in_file, 2, 2),
        )
        assertEquals(
            "1 nova visita",
            pt.resources.getQuantityString(R.plurals.transfer_new_visits, 1, 1),
        )
        assertEquals(
            "3 visitas adicionadas",
            pt.resources.getQuantityString(R.plurals.transfer_imported_added, 3, 3),
        )
        assertEquals(
            "2 visits added",
            context.resources.getQuantityString(R.plurals.transfer_imported_added, 2, 2),
        )
        assertEquals(
            "1 registo de viagem foi exportado.",
            pt.resources.getQuantityString(R.plurals.transfer_export_success_count, 1, 1),
        )
        assertEquals(
            "2 registos de viagem foram exportados.",
            pt.resources.getQuantityString(R.plurals.transfer_export_success_count, 2, 2),
        )
        assertEquals(
            "1 travel record was exported.",
            context.resources.getQuantityString(R.plurals.transfer_export_success_count, 1, 1),
        )
        assertEquals(
            "2 travel records were exported.",
            context.resources.getQuantityString(R.plurals.transfer_export_success_count, 2, 2),
        )
        assertEquals(
            "Poderá ter ficado um documento vazio ou incompleto no local escolhido. " +
                "Escolha um novo destino quando tentar novamente.",
            pt.getString(R.string.transfer_export_incomplete_document),
        )
    }

    @Test
    fun `all metadata countries resolve to a real name in English and Portuguese`() {
        val overrides = mapOf("XK" to context.getString(R.string.country_name_xk))
        val metadata = JSONObject(
            context.assets.open("countries_metadata.json").bufferedReader().use { it.readText() },
        )
        val problematic = mutableListOf<String>()

        var count = 0
        metadata.keys().forEach { code ->
            count += 1
            val name = metadata.getJSONObject(code).getString("name")
            listOf(Locale.ENGLISH, portuguese).forEach { locale ->
                val display = CountryLocalization.displayName(code, name, locale, overrides)
                if (display.isBlank() || display == code) {
                    problematic += "$code/${locale.language}: $display"
                }
            }
        }

        assertEquals(245, count)
        assertTrue("Countries without a usable display name: $problematic", problematic.isEmpty())
    }

    @Test
    fun `unsupported codes fall back instead of leaking a generic region label`() {
        val display = CountryLocalization.displayName("ZZ", "Atlantis", Locale.ENGLISH)

        assertEquals("Atlantis", display)
        assertFalse(display.equals("Unknown Region", ignoreCase = true))
    }

    private fun stringResourceIds(): List<Pair<String, Int>> = R.string::class.java.declaredFields
        .filter { it.type == Int::class.java }
        .map { field -> field.name to field.getInt(null) }

    private fun pluralResourceIds(): List<Pair<String, Int>> = R.plurals::class.java.declaredFields
        .filter { it.type == Int::class.java }
        .map { field -> field.name to field.getInt(null) }

    private fun formatArgumentCount(value: String): Int = Regex("%(?:\\d+\\$)?[a-zA-Z]").findAll(value).count()

    private fun formatPlaceholders(value: String): List<String> =
        Regex("%(?:\\d+\\$)?[a-zA-Z]").findAll(value).map { it.value }.sorted().toList()

    /** Flattens strings and plural items to `type/name[/quantity]` keys. */
    private fun parseResourceXml(directory: String): Map<String, String> {
        val file = listOf(
            File("src/main/res/$directory/strings.xml"),
            File("app/src/main/res/$directory/strings.xml"),
        ).firstOrNull { it.isFile } ?: error("Cannot find $directory/strings.xml")

        val document = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(file)
        val resources = linkedMapOf<String, String>()

        val strings = document.getElementsByTagName("string")
        for (index in 0 until strings.length) {
            val element = strings.item(index) as Element
            resources["string/${element.getAttribute("name")}"] = element.textContent
        }

        val plurals = document.getElementsByTagName("plurals")
        for (index in 0 until plurals.length) {
            val plural = plurals.item(index) as Element
            val items = plural.getElementsByTagName("item")
            for (itemIndex in 0 until items.length) {
                val item = items.item(itemIndex) as Element
                resources["plurals/${plural.getAttribute("name")}/${item.getAttribute("quantity")}"] =
                    item.textContent
            }
        }
        return resources
    }
}
