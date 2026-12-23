package com.thealgothrim.overworld.map

import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maplibre.geojson.Feature

class BuildingQueryTest {
  @Test
  fun anAnswerComesBack() = runBlocking {
    assertEquals(0, BuildingQuery { emptyList<Feature>() }.features(1_000)?.size)
  }

  @Test
  fun aMapThatNeverAnswersHoldsNobodyAndIsAskedOnce() = runBlocking {
    val asked = AtomicInteger()
    val never = CountDownLatch(1)
    val query = BuildingQuery { asked.incrementAndGet(); never.await(); emptyList<Feature>() }
    val from = System.nanoTime()
    assertNull(query.features(100))
    assertNull(query.features(100))
    assertNull(query.features(100))
    assertTrue("gave up in time", (System.nanoTime() - from) / 1_000_000 < 2_000)
    assertEquals("one thread left waiting, not one a question", 1, asked.get())
    // It answers after all: the next question goes through.
    never.countDown()
    assertEquals(0, query.features(1_000)?.size)
    assertEquals(2, asked.get())
  }

  @Test
  fun aCheckOnADeadMapGivesUpAtItsLimit() {
    assertTrue(BuildingQuery { emptyList<Feature>() }.answers(1_000))
    val dead = BuildingQuery { CountDownLatch(1).await(); emptyList<Feature>() }
    val from = System.nanoTime()
    assertEquals(false, dead.answers(100))
    // Known not to answer: the next taps don't wait at all.
    repeat(20) { assertEquals(false, dead.answers(100)) }
    assertTrue((System.nanoTime() - from) / 1_000_000 < 1_000)
  }

  @Test
  fun anAnswerIsNotKeptOnceHandedOver() = runBlocking {
    // 0.7.4 on Internal held the last answer until the next question: about 100 MB in Barcelona.
    val kept = java.util.Collections.synchronizedList(ArrayList<java.lang.ref.WeakReference<ByteArray>>())
    val query = BuildingQuery { ByteArray(1 shl 20).also { kept += java.lang.ref.WeakReference(it) } }
    suspend fun size() = query.features(1_000)?.size
    assertEquals(1 shl 20, size())
    // On a thread of its own: this one's stack may still hold what it was just handed.
    val gone = java.util.concurrent.CompletableFuture.supplyAsync {
      repeat(50) { if (kept[0].get() != null) { System.gc(); Thread.sleep(10) } }
      kept[0].get() == null
    }
    kotlinx.coroutines.delay(1)
    assertTrue("the answer was let go", gone.get())
    assertTrue("still asks", query.answers(1_000))
  }
}
