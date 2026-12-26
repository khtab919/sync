package com.example.ui.screens

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

internal fun syntheticNotice(id:Long=1L,readAt:Any=JSONObject.NULL)=JSONObject()
    .put("id",id).put("kind","published").put("title","إشعار تجريبي").put("body","محتوى اختباري")
    .put("reference","photo:2").put("created_at","2026-12-26T08:00:00+00:00").put("read_at",readAt)
internal fun syntheticNotices(unread:Any,vararg rows:JSONObject)=JSONObject().put("unread",unread)
    .put("items",JSONArray(rows.toList())).put("next_cursor",JSONObject.NULL)

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class NotificationOpeningReadPlanTest {
    @Test fun readySnapshotUsesOnlyCapturedTokenAndChecksAcknowledgement() {
        val input=syntheticNotices(115,syntheticNotice()).put("read_snapshot_state","ready")
            .put("read_snapshot_token","signed-snapshot").put("read_snapshot_count",115)
        val plan=notificationOpeningReadPlan(input)
        assertEquals(115,plan.count)
        assertEquals("signed-snapshot",plan.payload!!.getString("read_snapshot_token"))
        assertFalse(plan.payload!!.has("ids"))
        assertTrue(notificationReadAcknowledged(JSONObject().put("read",115),115))
        assertTrue(notificationReadAcknowledged(JSONObject().put("read",0),115)) // exact retry
        assertFalse(notificationReadAcknowledged(JSONObject().put("read",116),115))
        assertFalse(notificationReadAcknowledged(JSONObject().put("read",1.5),115))
        assertFalse(notificationReadAcknowledged(JSONObject().put("read","1"),115))
    }
    @Test fun emptyAndInvalidSnapshotsDoNotIssueWrites() {
        val ready=syntheticNotices(0).put("read_snapshot_state","ready").put("read_snapshot_token","signed").put("read_snapshot_count",0)
        assertNull(notificationOpeningReadPlan(ready).payload)
        assertNull(notificationOpeningReadPlan(syntheticNotices(500,syntheticNotice()).put("read_snapshot_state","too_many")).payload)
        assertNull(notificationOpeningReadPlan(syntheticNotices(5,syntheticNotice()).put("read_snapshot_state","ready").put("read_snapshot_count",5)).payload)
        val bad=syntheticNotices(1,syntheticNotice()).put("read_snapshot_token","bad")
        assertNull(notificationOpeningReadPlan(bad).payload)
        val wrongType=syntheticNotices(1,syntheticNotice()).put("read_snapshot_state","ready").put("read_snapshot_token","signed").put("read_snapshot_count","1")
        assertNull(notificationOpeningReadPlan(wrongType).payload)
    }
    @Test fun legacySnapshotMarksOnlyDisplayedUnreadIdsIncludingLongId() {
        val input=syntheticNotices(200,syntheticNotice(4000000001L),syntheticNotice(2,"2026-12-26T08:00:00+00:00"))
        val plan=notificationOpeningReadPlan(input)
        assertEquals(1,plan.count)
        assertEquals(4000000001L,plan.payload!!.getJSONArray("ids").getLong(0))
        assertNotNull(plan.warning)
    }
    @Test fun badgeMustBeServerCountNotFabricated() {
        assertEquals(3,JSONObject().put("unread",3).notificationUnreadCount())
        assertNull(JSONObject().put("unread",-1).notificationUnreadCount())
        assertNull(JSONObject().put("unread","0").notificationUnreadCount())
        assertNull(JSONObject().notificationUnreadCount())
        assertNull(strictNonnegativeCount(1.5))
        assertNull(strictNonnegativeCount("0"))
    }
    @Test fun malformedEnvelopeNeverMarksOrReplacesKnownCount() {
        val malformed=listOf(JSONObject(),syntheticNotices("0",syntheticNotice()),
            syntheticNotices(1).put("items",JSONObject()),
            syntheticNotices(1,syntheticNotice().put("id","1")),
            syntheticNotices(1,syntheticNotice().put("id",1.5)),
            syntheticNotices(2,syntheticNotice(),syntheticNotice()),
            syntheticNotices(1,syntheticNotice().apply{remove("read_at")}),
            syntheticNotices(1,syntheticNotice().put("read_at",false)),
            syntheticNotices(1,syntheticNotice().put("title",JSONArray())),
            syntheticNotices(1,syntheticNotice()).put("next_cursor","/api/anything"))
        malformed.forEach { row ->
            assertNull(notificationPage(row))
            assertNull(notificationOpeningReadPlan(row).payload)
            assertNotNull(notificationOpeningReadPlan(row).warning)
        }
        assertEquals(0,notificationPage(syntheticNotices(0))!!.unread)
        assertEquals("99",notificationPage(syntheticNotices(3,syntheticNotice(100)).put("next_cursor","99"))!!.cursor)
        assertTrue(notificationTimestampLabel(syntheticNotice()).isNotBlank())
    }
}
