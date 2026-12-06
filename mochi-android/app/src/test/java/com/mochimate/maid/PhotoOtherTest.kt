package com.mochimate.maid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PhotoOtherTest {
    @Test fun readsCommentForOtherPhoto() {
        assertEquals("わぁ、ねこちゃん！おなか出して寝てますね♪", PhotoRecord.otherComment("""{"other": true, "comment": "わぁ、ねこちゃん！おなか出して寝てますね♪"}"""))
    }

    @Test fun noCommentForFood() {
        assertNull(PhotoRecord.otherComment("""{"food": true, "items": []}"""))
    }

    @Test fun photoStaysInChatLog() {
        val c = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val st = ChatStore(c)
        st.add(ChatMessage(true, "📷 写真", 1L, image = "p1.jpg"))
        assertEquals("p1.jpg", st.messages().last().image)
    }
}
