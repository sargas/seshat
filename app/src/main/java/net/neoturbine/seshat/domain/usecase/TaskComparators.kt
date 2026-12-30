package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.model.Task

internal val MonthlySpreadTaskComparator: Comparator<Task> =
    compareByDescending<Task> { it.carryoverCount }
        .thenBy { it.loggedDate }
        .thenBy { it.createdAt }
        .thenBy { it.sortOrder }
        .thenBy { it.id }

internal val ChronologicalDailyTaskComparator: Comparator<Task> =
    compareBy<Task> { it.loggedDate }
        .thenBy { it.createdAt }
        .thenBy { it.sortOrder }
        .thenBy { it.id }

internal val ReverseChronologicalDailyTaskComparator: Comparator<Task> =
    compareByDescending<Task> { it.createdAt }
        .thenByDescending { it.sortOrder }
        .thenBy { it.id }

internal val ExportTaskComparator: Comparator<Task> =
    compareBy<Task> { it.activeMonth }
        .thenBy { it.loggedDate }
        .thenBy { it.createdAt }
        .thenBy { it.sortOrder }
        .thenBy { it.id }
