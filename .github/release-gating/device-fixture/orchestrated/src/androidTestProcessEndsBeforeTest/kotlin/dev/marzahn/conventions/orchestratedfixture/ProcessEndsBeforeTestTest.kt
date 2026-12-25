package dev.marzahn.conventions.orchestratedfixture

import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.BeforeClass
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ProcessEndsBeforeTestTest {
    @Test
    fun firstTest() = Unit

    @Test
    fun secondTest() = Unit

    companion object {
        @BeforeClass
        @JvmStatic
        fun endTheProcessBeforeTheSecondTestStarts() {
            if (thisProcessRuns("secondTest")) Process.killProcess(Process.myPid())
        }
    }
}
