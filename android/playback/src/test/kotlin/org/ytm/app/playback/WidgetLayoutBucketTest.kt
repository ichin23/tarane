package org.ytm.app.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetLayoutBucketTest {
    @Test
    fun selectsCompactBarAndExpandedBucketsBySize() {
        assertEquals(WidgetBucket.COMPACT, NowPlayingWidget.selectBucket(widthDp = 160, heightDp = 64))
        assertEquals(WidgetBucket.COMPACT, NowPlayingWidget.selectBucket(widthDp = 299, heightDp = 110))
        assertEquals(WidgetBucket.COMPACT, NowPlayingWidget.selectBucket(widthDp = 180, heightDp = 160))
        assertEquals(WidgetBucket.BAR, NowPlayingWidget.selectBucket(widthDp = 300, heightDp = 64))
        assertEquals(WidgetBucket.BAR, NowPlayingWidget.selectBucket(widthDp = 320, heightDp = 151))
        assertEquals(WidgetBucket.EXPANDED, NowPlayingWidget.selectBucket(widthDp = 200, heightDp = 152))
        assertEquals(WidgetBucket.EXPANDED, NowPlayingWidget.selectBucket(widthDp = 320, heightDp = 220))
    }

    @Test
    fun computesSixBytesPerPixelMemoryCap() {
        assertEquals(6L * 1080L * 2400L, NowPlayingWidget.widgetMemoryCapBytes(1080, 2400))
        assertEquals(6L, NowPlayingWidget.widgetMemoryCapBytes(0, -10))
    }
}
