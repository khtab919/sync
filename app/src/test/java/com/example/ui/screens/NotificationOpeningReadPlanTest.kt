package com.example.ui.screens

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class NotificationOpeningReadPlanTest {
    @Test fun readySnapshotUsesOnlyCapturedTokenAndChecksAcknowledgement() {
        val input=JSONObject().put("read_snapshot_state","ready").put("read_snapshot_token","signed-snapshot").put("read_snapshot_count",115)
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
        val ready=JSONObject().put("read_snapshot_state","ready").put("read_snapshot_token","signed").put("read_snapshot_count",0)
        assertNull(notificationOpeningReadPlan(ready).payload)
        assertNull(notificationOpeningReadPlan(JSONObject().put("read_snapshot_state","too_many")).payload)
        assertNull(notificationOpeningReadPlan(JSONObject().put("read_snapshot_state","ready").put("read_snapshot_count",5)).payload)
        val bad=JSONObject().put("read_snapshot_token","bad").put("items",JSONArray().put(JSONObject().put("id",1).put("read_at",JSONObject.NULL)))
        assertNull(notificationOpeningReadPlan(bad).payload)
    }
    @Test fun legacySnapshotMarksOnlyDisplayedUnreadIdsIncludingLongId() {
        val rows=JSONArray().put(JSONObject().put("id",4000000001L).put("read_at",JSONObject.NULL))
            .put(JSONObject().put("id",2).put("read_at","read"))
            .put(JSONObject().put("id",3))
            .put(JSONObject().put("id",4000000001L).put("read_at",JSONObject.NULL))
        val plan=notificationOpeningReadPlan(JSONObject().put("unread",200).put("items",rows))
        assertEquals(1,plan.count)
        assertEquals(4000000001L,plan.payload!!.getJSONArray("ids").getLong(0))
        assertNotNull(plan.warning)
    }
    @Test fun badgeMustBeServerCountNotFabricated() {
        assertEquals(3,JSONObject().put("unread",3).notificationUnreadCount())
        assertNull(JSONObject().put("unread",-1).notificationUnreadCount())
        assertNull(JSONObject().put("unread","0").notificationUnreadCount())
        assertNull(JSONObject().notificationUnreadCount())
    }
}
