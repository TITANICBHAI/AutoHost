package app.autohost.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WorkerSlotsTest {

    @Test
    fun `a slot in use is not given out again`() {
        val slots = WorkerSlots(4)
        val long = slots.take()!!

        repeat(20) {
            val short = slots.take()!!
            assert(short.slot != long.slot)
            short.release()
        }
    }

    @Test
    fun `there is none left when every one is in use`() {
        val slots = WorkerSlots(2)
        slots.take()
        slots.take()

        assertNull(slots.take())
    }

    @Test
    fun `the slot freed longest ago goes out first`() {
        val slots = WorkerSlots(3)
        val first = slots.take()!!
        val second = slots.take()!!
        first.release()

        assertEquals(2, slots.take()!!.slot)
        second.release()
        assertEquals(first.slot, slots.take()!!.slot)
    }

    @Test
    fun `releasing twice does not free a slot someone else has since`() {
        val slots = WorkerSlots(1)
        val old = slots.take()!!
        old.release()
        assertNotNull(slots.take())

        old.release()

        assertNull(slots.take())
    }
}
