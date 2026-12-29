package net.neoturbine.seshat.data.remote

import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.ArchivedMonthsPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mockito.Mockito
import java.time.YearMonth

class FirestoreArchiveQueriesTest {
    @Test
    fun `fetchArchivedMonthsPage queries descending limit plus one filters invalid docs and respects source`() =
        runTest {
            val col = Mockito.mock(CollectionReference::class.java)
            val serverQuery =
                stubSelfReturningQuery(
                    source = Source.SERVER,
                    Tasks.forResult(
                        stubQueryPage(
                            stubArchivedMonthSnapshot("2026-11"),
                            stubArchivedMonthSnapshot("2026-10"),
                            stubArchivedMonthSnapshot("2026-09"),
                        ),
                    ),
                )
            Mockito.`when`(col.whereLessThan("yearMonth", "2026-12")).thenReturn(serverQuery)

            val fullPage =
                fetchArchivedMonthsPage(
                    archivedMonthsCol = col,
                    beforeMonth = YearMonth.of(2026, 12),
                    pageSize = 2,
                    source = Source.SERVER,
                )

            assertEquals(
                ArchivedMonthsPage(
                    months = listOf(YearMonth.of(2026, 11), YearMonth.of(2026, 10)),
                    hasMore = true,
                ),
                fullPage,
            )
            Mockito.verify(col).whereLessThan("yearMonth", "2026-12")
            Mockito.verify(serverQuery).orderBy("yearMonth", Query.Direction.DESCENDING)
            Mockito.verify(serverQuery).limit(3L)
            Mockito.verify(serverQuery).get(Source.SERVER)

            val filteredCacheQuery =
                stubSelfReturningQuery(
                    source = Source.CACHE,
                    Tasks.forResult(
                        stubQueryPage(
                            stubArchivedMonthSnapshot("2026-12"),
                            stubArchivedMonthSnapshot("bad-id"),
                            stubArchivedMonthSnapshot("2026-11"),
                        ),
                    ),
                )
            Mockito.`when`(col.whereLessThan("yearMonth", "2026-12")).thenReturn(filteredCacheQuery)

            val filteredPage =
                fetchArchivedMonthsPage(
                    archivedMonthsCol = col,
                    beforeMonth = YearMonth.of(2026, 12),
                    pageSize = 3,
                    source = Source.CACHE,
                )

            assertEquals(
                ArchivedMonthsPage(
                    months = listOf(YearMonth.of(2026, 11)),
                    hasMore = false,
                ),
                filteredPage,
            )
            Mockito.verify(filteredCacheQuery).limit(4L)
            Mockito.verify(filteredCacheQuery).get(Source.CACHE)

            val singleDocQuery =
                stubSelfReturningQuery(
                    source = Source.SERVER,
                    Tasks.forResult(stubQueryPage(stubArchivedMonthSnapshot("2026-11"))),
                )
            Mockito.`when`(col.whereLessThan("yearMonth", "2026-12")).thenReturn(singleDocQuery)

            val singlePage =
                fetchArchivedMonthsPage(
                    archivedMonthsCol = col,
                    beforeMonth = YearMonth.of(2026, 12),
                    pageSize = 2,
                    source = Source.SERVER,
                )

            assertEquals(
                ArchivedMonthsPage(
                    months = listOf(YearMonth.of(2026, 11)),
                    hasMore = false,
                ),
                singlePage,
            )
        }

    @Test
    fun `nextUnknownMonth skips known months and returns null when covered or empty`() {
        val sep = YearMonth.of(2026, 9)
        val oct = YearMonth.of(2026, 10)
        val nov = YearMonth.of(2026, 11)
        val dec = YearMonth.of(2026, 12)

        assertNull(nextUnknownMonth(dec, dec, emptySet()))
        assertNull(nextUnknownMonth(dec, nov, emptySet()))
        assertNull(nextUnknownMonth(oct, dec, setOf(oct, nov)))
        assertEquals(nov, nextUnknownMonth(sep, dec, setOf(sep, oct)))
        assertEquals(sep, nextUnknownMonth(sep, dec, setOf(oct)))
    }

    @Test
    fun `fetchNonEmptyMonthsInRange probes gaps with limit 1 and stops on empty or out-of-bounds`() =
        runTest {
            val tasksCol = Mockito.mock(CollectionReference::class.java)
            val foundSepDoc =
                Mockito.mock(DocumentSnapshot::class.java).also {
                    Mockito.`when`(it.getString("activeMonth")).thenReturn("2026-09")
                }
            val firstProbe =
                stubSelfReturningQuery(
                    source = Source.SERVER,
                    Tasks.forResult(stubQueryPage(foundSepDoc)),
                )
            val secondProbe =
                stubSelfReturningQuery(
                    source = Source.SERVER,
                    Tasks.forResult(stubEmptyPage()),
                )
            Mockito.`when`(tasksCol.whereGreaterThanOrEqualTo("activeMonth", "2026-09")).thenReturn(firstProbe)
            Mockito.`when`(tasksCol.whereGreaterThanOrEqualTo("activeMonth", "2026-11")).thenReturn(secondProbe)

            val discovered =
                fetchNonEmptyMonthsInRange(
                    tasksCol = tasksCol,
                    startInclusive = YearMonth.of(2026, 9),
                    endExclusive = YearMonth.of(2026, 12),
                    knownNonEmptyMonths = setOf(YearMonth.of(2026, 10)),
                    source = Source.SERVER,
                )

            assertEquals(setOf(YearMonth.of(2026, 9)), discovered)
            Mockito.verify(firstProbe).whereLessThan("activeMonth", "2026-12")
            Mockito.verify(firstProbe).orderBy("activeMonth", Query.Direction.ASCENDING)
            Mockito.verify(firstProbe).limit(1L)
            Mockito.verify(firstProbe).get(Source.SERVER)
            Mockito.verify(secondProbe).whereLessThan("activeMonth", "2026-12")
            Mockito.verify(secondProbe).orderBy("activeMonth", Query.Direction.ASCENDING)
            Mockito.verify(secondProbe).limit(1L)
            Mockito.verify(secondProbe).get(Source.SERVER)

            val outOfBoundsDoc =
                Mockito.mock(DocumentSnapshot::class.java).also {
                    Mockito.`when`(it.getString("activeMonth")).thenReturn("2026-12")
                }
            val outOfBoundsProbe =
                stubSelfReturningQuery(
                    source = Source.CACHE,
                    Tasks.forResult(stubQueryPage(outOfBoundsDoc)),
                )
            Mockito.`when`(tasksCol.whereGreaterThanOrEqualTo("activeMonth", "2026-09")).thenReturn(outOfBoundsProbe)

            val stoppedEarly =
                fetchNonEmptyMonthsInRange(
                    tasksCol = tasksCol,
                    startInclusive = YearMonth.of(2026, 9),
                    endExclusive = YearMonth.of(2026, 12),
                    knownNonEmptyMonths = emptySet(),
                    source = Source.CACHE,
                )

            assertEquals(emptySet<YearMonth>(), stoppedEarly)
            Mockito.verify(outOfBoundsProbe).get(Source.CACHE)
        }
}
