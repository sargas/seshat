package net.neoturbine.seshat.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DataExtractionRulesTest {
    @Test
    fun `data_extraction_rules includes only DataStore preferences and excludes database domain`() {
        val rulesFile =
            listOf(
                File("src/main/res/xml/data_extraction_rules.xml"),
                File("app/src/main/res/xml/data_extraction_rules.xml"),
            ).first { it.isFile }

        val xml = rulesFile.readText()
        assertTrue(
            "Cloud backup must require device encryption capabilities",
            xml.contains("""disableIfNoEncryptionCapabilities="true""""),
        )
        assertTrue(
            "Backup rules must include DataStore preferences file",
            xml.contains("""<include domain="file" path="datastore/seshat_preferences.preferences_pb" />"""),
        )
        assertFalse(
            "Backup rules must not include Firestore's SQLite database domain",
            xml.contains("""<include domain="database""""),
        )
        assertFalse(
            "Uncommitted rollover drafts must remain excluded from Android backup",
            xml.contains("seshat_rollover_drafts.json"),
        )
        assertFalse(
            "Unfinished quick capture drafts must remain excluded from Android backup",
            xml.contains("seshat_quick_capture_drafts.json"),
        )
    }
}
