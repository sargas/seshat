package net.neoturbine.seshat.architecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Verifies `.github/dependabot.yml` stays aligned with `gradle/libs.versions.toml`
 * so new catalog dependencies are never silently left ungrouped or misrouted,
 * and ensures AGP major gating, cooldowns, and scheduling remain intact.
 */
class DependabotConfigTest {
    private val repoRoot: File by lazy { locateRepoRoot() }
    private val dependabotConfig: DependabotConfig by lazy {
        parseDependabotYaml(File(repoRoot, ".github/dependabot.yml"))
    }
    private val versionCatalog: VersionCatalog by lazy {
        parseVersionCatalog(File(repoRoot, "gradle/libs.versions.toml"))
    }

    @Test
    fun `dependabot configures github actions gradle and bundler with central cron schedule cooldown and commits`() {
        assertEquals(2, dependabotConfig.version)
        assertEquals(setOf("github-actions", "gradle", "bundler"), dependabotConfig.updates.keys)

        val actions = dependabotConfig.updates.getValue("github-actions")
        assertEquals(listOf("/", "/.github/actions/setup-android-ci"), actions.directories)
        assertEquals("cron", actions.scheduleInterval)
        assertEquals("0 17 * * 1,4,6", actions.scheduleCronjob)
        assertEquals("America/Chicago", actions.scheduleTimezone)
        assertEquals("3", actions.cooldownDefaultDays)
        assertEquals("chore(ci)", actions.commitPrefix)
        assertTrue(actions.labels.containsAll(listOf("dependencies", "github-actions")))

        val actionsGroup = actions.groups.getValue("github-actions")
        assertEquals(listOf("*"), actionsGroup.patterns)
        assertEquals(listOf("minor", "patch"), actionsGroup.updateTypes)

        val gradle = dependabotConfig.updates.getValue("gradle")
        assertEquals(listOf("/"), gradle.directories)
        assertEquals("cron", gradle.scheduleInterval)
        assertEquals("0 17 * * 1,4,6", gradle.scheduleCronjob)
        assertEquals("America/Chicago", gradle.scheduleTimezone)
        assertEquals("3", gradle.cooldownDefaultDays)
        assertEquals("7", gradle.cooldownMajorDays)
        assertEquals("chore(deps)", gradle.commitPrefix)
        assertTrue(gradle.labels.containsAll(listOf("dependencies", "gradle")))

        val bundler = dependabotConfig.updates.getValue("bundler")
        assertEquals(listOf("/"), bundler.directories)
        assertEquals("cron", bundler.scheduleInterval)
        assertEquals("0 17 * * 1,4,6", bundler.scheduleCronjob)
        assertEquals("America/Chicago", bundler.scheduleTimezone)
        assertEquals("3", bundler.cooldownDefaultDays)
        assertEquals("chore(ci)", bundler.commitPrefix)
        assertTrue(bundler.labels.containsAll(listOf("dependencies", "bundler")))
    }

    @Test
    fun `gradle dependabot ignores major AGP updates and keeps AGP isolated from dependency groups`() {
        val gradle = dependabotConfig.updates.getValue("gradle")

        val agpIgnoreNames =
            gradle.ignores
                .filter { "version-update:semver-major" in it.updateTypes }
                .map { it.dependencyName }

        assertTrue(
            "Expected com.android.application major updates to be ignored",
            agpIgnoreNames.any { globMatches(it, "com.android.application") } &&
                agpIgnoreNames.any { globMatches(it, "com.android.application:com.android.application.gradle.plugin") },
        )
        assertTrue(
            "Expected com.android.tools.build:gradle major updates to be ignored",
            agpIgnoreNames.any { globMatches(it, "com.android.tools.build:gradle") },
        )

        val agpCandidates =
            listOf(
                "com.android.application",
                "com.android.application:com.android.application.gradle.plugin",
                "com.android.tools.build:gradle",
            )
        for (candidate in agpCandidates) {
            val matchingGroups = gradle.matchingGroups(candidate)
            assertTrue(
                "AGP coordinate '$candidate' must remain isolated, but matched groups: $matchingGroups",
                matchingGroups.isEmpty(),
            )
        }
    }

    @Test
    fun `every version catalog library and non-AGP plugin maps to exactly one gradle dependabot group`() {
        val gradle = dependabotConfig.updates.getValue("gradle")
        assertFalse("Expected libraries in gradle/libs.versions.toml", versionCatalog.libraries.isEmpty())
        assertFalse("Expected plugins in gradle/libs.versions.toml", versionCatalog.plugins.isEmpty())

        val matchedGroups = mutableSetOf<String>()

        for (coordinate in versionCatalog.libraries) {
            val groups = gradle.matchingGroups(coordinate)
            assertEquals(
                "Library '$coordinate' should match exactly one Dependabot group, matched: $groups",
                1,
                groups.size,
            )
            matchedGroups += groups.single()
        }

        for (pluginId in versionCatalog.plugins) {
            val markerCoordinate = "$pluginId:$pluginId.gradle.plugin"
            if (pluginId in ISOLATED_PLUGIN_IDS) {
                assertTrue(
                    "Isolated plugin '$pluginId' must not match any group",
                    gradle.matchingGroups(pluginId).isEmpty() && gradle.matchingGroups(markerCoordinate).isEmpty(),
                )
                continue
            }

            val idGroups = gradle.matchingGroups(pluginId)
            val markerGroups = gradle.matchingGroups(markerCoordinate)
            assertEquals(
                "Plugin ID '$pluginId' should match exactly one Dependabot group, matched: $idGroups",
                1,
                idGroups.size,
            )
            assertEquals(
                "Plugin marker '$markerCoordinate' should match the same group as '$pluginId'",
                idGroups,
                markerGroups,
            )
            matchedGroups += idGroups.single()
        }

        assertEquals(
            "Every configured Gradle Dependabot group should match at least one catalog entry",
            gradle.groups.keys,
            matchedGroups,
        )
    }

    private fun locateRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").canonicalFile
        while (dir != null) {
            if (File(dir, ".github/dependabot.yml").isFile && File(dir, "gradle/libs.versions.toml").isFile) {
                return dir
            }
            dir = dir.parentFile
        }
        error("Unable to locate repository root containing .github/dependabot.yml and gradle/libs.versions.toml")
    }

    private fun parseVersionCatalog(file: File): VersionCatalog {
        val libraries = mutableListOf<String>()
        val plugins = mutableListOf<String>()
        var section = ""

        val libraryRegex = Regex("""group\s*=\s*"([^"]+)".*name\s*=\s*"([^"]+)"""")
        val pluginRegex = Regex("""id\s*=\s*"([^"]+)"""")

        val lines =
            file
                .readLines()
                .map { it.substringBefore('#').trim() }
                .filter { it.isNotEmpty() }

        for (line in lines) {
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.removeSurrounding("[", "]")
            } else {
                when (section) {
                    "libraries" -> {
                        libraryRegex.find(line)?.let { match ->
                            libraries += "${match.groupValues[1]}:${match.groupValues[2]}"
                        }
                    }

                    "plugins" -> {
                        pluginRegex.find(line)?.let { match ->
                            plugins += match.groupValues[1]
                        }
                    }
                }
            }
        }
        return VersionCatalog(libraries = libraries, plugins = plugins)
    }

    private fun parseDependabotYaml(file: File): DependabotConfig {
        val lines =
            file
                .readLines()
                .map { it.substringBefore('#').trimEnd() }
                .filter { it.isNotBlank() }

        var version = 0
        val updates = linkedMapOf<String, UpdateConfig>()
        var current: MutableUpdateConfig? = null
        var section = ""
        var currentGroup: MutableGroupConfig? = null
        var groupField = ""
        var currentIgnore: MutableIgnoreRule? = null
        var ignoreField = ""

        for (line in lines) {
            val indent = line.indexOfFirst { !it.isWhitespace() }
            val content = line.trim()

            when {
                indent == 0 && content.startsWith("version:") -> {
                    version = content.substringAfter(':').trim().toInt()
                }

                indent == 2 && content.startsWith("- package-ecosystem:") -> {
                    current?.let { updates[it.ecosystem] = it.toImmutable() }
                    current = MutableUpdateConfig(unquote(content.substringAfter(':')))
                    section = ""
                    currentGroup = null
                    groupField = ""
                    currentIgnore = null
                    ignoreField = ""
                }

                indent == 4 && current != null -> {
                    val (key, rawValue) = splitKeyValue(content)
                    section = key
                    currentGroup = null
                    groupField = ""
                    currentIgnore = null
                    ignoreField = ""
                    if (key == "directory") current.directories += unquote(rawValue)
                }

                indent == 6 && current != null -> {
                    handleIndent6(
                        current = current,
                        section = section,
                        content = content,
                        onGroup = {
                            currentGroup = it
                            groupField = ""
                        },
                        onIgnore = {
                            currentIgnore = it
                            ignoreField = ""
                        },
                    )
                }

                indent == 8 && current != null -> {
                    handleIndent8(
                        section = section,
                        content = content,
                        currentGroup = currentGroup,
                        currentIgnore = currentIgnore,
                        onGroupField = { groupField = it },
                        onIgnoreField = { ignoreField = it },
                    )
                }

                indent == 10 && content.startsWith("- ") -> {
                    val value = unquote(content.removePrefix("- "))
                    val group = currentGroup
                    val ignore = currentIgnore
                    if (section == "groups" && group != null) {
                        when (groupField) {
                            "patterns" -> group.patterns += value
                            "exclude-patterns" -> group.excludePatterns += value
                            "update-types" -> group.updateTypes += value
                        }
                    } else if (section == "ignore" && ignore != null && ignoreField == "update-types") {
                        ignore.updateTypes += value
                    }
                }
            }
        }
        current?.let { updates[it.ecosystem] = it.toImmutable() }
        return DependabotConfig(version = version, updates = updates)
    }

    private fun handleIndent6(
        current: MutableUpdateConfig,
        section: String,
        content: String,
        onGroup: (MutableGroupConfig) -> Unit,
        onIgnore: (MutableIgnoreRule) -> Unit,
    ) {
        when (section) {
            "directories" -> {
                if (content.startsWith("- ")) current.directories += unquote(content.removePrefix("- "))
            }

            "schedule" -> {
                val (key, value) = splitKeyValue(content)
                when (key) {
                    "interval" -> current.scheduleInterval = unquote(value)
                    "cronjob" -> current.scheduleCronjob = unquote(value)
                    "timezone" -> current.scheduleTimezone = unquote(value)
                }
            }

            "cooldown" -> {
                val (key, value) = splitKeyValue(content)
                when (key) {
                    "default-days" -> current.cooldownDefaultDays = unquote(value)
                    "semver-major-days" -> current.cooldownMajorDays = unquote(value)
                }
            }

            "commit-message" -> {
                val (key, value) = splitKeyValue(content)
                if (key == "prefix") current.commitPrefix = unquote(value)
            }

            "labels" -> {
                if (content.startsWith("- ")) current.labels += unquote(content.removePrefix("- "))
            }

            "ignore" -> {
                if (content.startsWith("- dependency-name:")) {
                    val rule = MutableIgnoreRule(unquote(content.substringAfter(':')))
                    current.ignores += rule
                    onIgnore(rule)
                }
            }

            "groups" -> {
                val groupName = content.substringBefore(':').trim()
                val group = MutableGroupConfig(groupName)
                current.groups[groupName] = group
                onGroup(group)
            }
        }
    }

    private fun handleIndent8(
        section: String,
        content: String,
        currentGroup: MutableGroupConfig?,
        currentIgnore: MutableIgnoreRule?,
        onGroupField: (String) -> Unit,
        onIgnoreField: (String) -> Unit,
    ) {
        val (key, _) = splitKeyValue(content)
        when (section) {
            "groups" -> if (currentGroup != null) onGroupField(key)
            "ignore" -> if (currentIgnore != null) onIgnoreField(key)
        }
    }

    private fun splitKeyValue(line: String): Pair<String, String> {
        val idx = line.indexOf(':')
        return if (idx == -1) {
            line to ""
        } else {
            line.substring(0, idx).trim() to line.substring(idx + 1).trim()
        }
    }

    private fun unquote(value: String): String = value.trim().removeSurrounding("\"").removeSurrounding("'")

    private fun globMatches(
        pattern: String,
        value: String,
    ): Boolean {
        val regexPattern =
            buildString {
                append("^")
                for (ch in pattern) {
                    when (ch) {
                        '*' -> append(".*")
                        '?' -> append('.')
                        else -> append(Regex.escape(ch.toString()))
                    }
                }
                append("$")
            }
        return Regex(regexPattern).matches(value)
    }

    private fun UpdateConfig.matchingGroups(coordinate: String): List<String> =
        groups.values
            .filter { group ->
                val included = group.patterns.any { pattern -> globMatches(pattern, coordinate) }
                val excluded = group.excludePatterns.any { pattern -> globMatches(pattern, coordinate) }
                included && !excluded
            }.map { it.name }

    private data class VersionCatalog(
        val libraries: List<String>,
        val plugins: List<String>,
    )

    private data class DependabotConfig(
        val version: Int,
        val updates: Map<String, UpdateConfig>,
    )

    private data class UpdateConfig(
        val ecosystem: String,
        val directories: List<String>,
        val scheduleInterval: String,
        val scheduleCronjob: String,
        val scheduleTimezone: String,
        val cooldownDefaultDays: String,
        val cooldownMajorDays: String,
        val commitPrefix: String,
        val labels: List<String>,
        val ignores: List<IgnoreRule>,
        val groups: Map<String, GroupConfig>,
    )

    private data class IgnoreRule(
        val dependencyName: String,
        val updateTypes: List<String>,
    )

    private data class GroupConfig(
        val name: String,
        val patterns: List<String>,
        val excludePatterns: List<String>,
        val updateTypes: List<String>,
    )

    private class MutableUpdateConfig(
        val ecosystem: String,
    ) {
        val directories = mutableListOf<String>()
        var scheduleInterval: String = ""
        var scheduleCronjob: String = ""
        var scheduleTimezone: String = ""
        var cooldownDefaultDays: String = ""
        var cooldownMajorDays: String = ""
        var commitPrefix: String = ""
        val labels = mutableListOf<String>()
        val ignores = mutableListOf<MutableIgnoreRule>()
        val groups = linkedMapOf<String, MutableGroupConfig>()

        fun toImmutable(): UpdateConfig =
            UpdateConfig(
                ecosystem = ecosystem,
                directories = directories.toList(),
                scheduleInterval = scheduleInterval,
                scheduleCronjob = scheduleCronjob,
                scheduleTimezone = scheduleTimezone,
                cooldownDefaultDays = cooldownDefaultDays,
                cooldownMajorDays = cooldownMajorDays,
                commitPrefix = commitPrefix,
                labels = labels.toList(),
                ignores = ignores.map { IgnoreRule(it.dependencyName, it.updateTypes.toList()) },
                groups =
                    groups.mapValues { (_, group) ->
                        GroupConfig(
                            name = group.name,
                            patterns = group.patterns.toList(),
                            excludePatterns = group.excludePatterns.toList(),
                            updateTypes = group.updateTypes.toList(),
                        )
                    },
            )
    }

    private class MutableIgnoreRule(
        val dependencyName: String,
    ) {
        val updateTypes = mutableListOf<String>()
    }

    private class MutableGroupConfig(
        val name: String,
    ) {
        val patterns = mutableListOf<String>()
        val excludePatterns = mutableListOf<String>()
        val updateTypes = mutableListOf<String>()
    }

    private companion object {
        val ISOLATED_PLUGIN_IDS = setOf("com.android.application")
    }
}
