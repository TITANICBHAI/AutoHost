package app.autohost.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskCardModelTest {

    @Test fun `a macro or a script made in the app can be changed`() {
        assertEquals(TaskCardModel.OwnKind.MACRO, TaskCardModel.ownKind("macro-a-1", "app.autohost.macro.a-1"))
        assertEquals(TaskCardModel.OwnKind.SCRIPT, TaskCardModel.ownKind("script-b-2", "app.autohost.script.b-2"))
    }

    @Test fun `a folder someone else made is left alone`() {
        assertNull(TaskCardModel.ownKind("my-task", "com.example.task"))
        assertNull(TaskCardModel.ownKind("macro-a-1", "com.example.task"))
        assertNull(TaskCardModel.ownKind("my-task", "app.autohost.macro.a-1"))
    }

    @Test fun `a task that only starts by hand has no switch`() {
        assertNull(TaskCardModel.automatic(emptyList()))
    }

    @Test fun `the switch is on while any time or event is on`() {
        assertEquals(true, TaskCardModel.automatic(listOf(false, true)))
        assertEquals(false, TaskCardModel.automatic(listOf(false, false)))
    }

    @Test fun `copies are numbered and never nested`() {
        assertEquals("Morning (copy)", TaskCardModel.copyName("Morning", listOf("Morning")))
        assertEquals("Morning (copy 2)", TaskCardModel.copyName("Morning", listOf("Morning", "Morning (copy)")))
        assertEquals("Morning (copy 2)", TaskCardModel.copyName("Morning (copy)", listOf("Morning", "Morning (copy)")))
    }
}
