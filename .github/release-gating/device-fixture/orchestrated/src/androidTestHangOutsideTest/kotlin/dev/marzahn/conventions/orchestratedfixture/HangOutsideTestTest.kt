package dev.marzahn.conventions.orchestratedfixture

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.BeforeClass
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.util.concurrent.CountDownLatch

@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class HangOutsideTestTest {
    @Test
    fun firstTest() = Unit

    @Test
    fun secondTest() = Unit

    companion object {
        @BeforeClass
        @JvmStatic
        fun hangBeforeTheSecondTestStarts() {
            if (thisProcessRuns("secondTest")) CountDownLatch(1).await()
        }
    }
}
