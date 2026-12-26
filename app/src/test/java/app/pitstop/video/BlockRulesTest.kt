package app.pitstop.video

import app.pitstop.video.bilibili.BiliLiveParse
import app.pitstop.video.bilibili.BiliZones
import app.pitstop.video.core.BlockCodec
import app.pitstop.video.core.BlockMatcher
import app.pitstop.video.core.BlockRules
import app.pitstop.video.core.BlockedCategory
import app.pitstop.video.core.BlockedVideo
import app.pitstop.video.core.Category
import app.pitstop.video.core.Creator
import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.core.groupBlock
import app.pitstop.video.live.DouyuParse
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Blocking single videos and categories, and the blocked.json format (old and new). */
class BlockRulesTest {
    private fun bili(id: String, cat: Category? = null, source: SourceId = SourceId.BILIBILI) =
        VideoItem(source, id, "t", author = "up", authorId = "1", category = cat)

    @Test fun blockedVideoMatchesOnBothSidesOfThePlatform() {
        val m = BlockMatcher(BlockRules(videos = listOf(BlockedVideo(SourceId.BILIBILI, "BV1", "x"))))
        assertTrue(m.blocks(bili("BV1"), null))
        assertTrue(m.blocks(bili("BV1", source = SourceId.BILI_MUSIC), null))
        assertFalse(m.blocks(bili("BV2"), null))
        assertFalse(m.blocks(VideoItem(SourceId.YOUTUBE, "BV1", "t"), null))
    }

    @Test fun zoneBlocksItsSubZonesByKeyOrName() {
        val zone = BiliZones.Zone(1011, "知识", "knowledge", listOf(BiliZones.Zone(2094, "科学科普", "science"), BiliZones.Zone(2095, "社科", "social")))
        val m = BlockMatcher(BlockRules(categories = listOf(BiliZones.block(SourceId.BILIBILI, zone))))
        assertTrue(m.blocks(bili("a", Category("2094", "科学科普")), null))
        // An older id with a known name still matches by the name.
        assertTrue(m.blocks(bili("b", Category("201", "社科")), null))
        assertFalse(m.blocks(bili("c", Category("17", "单机游戏")), null))
        assertFalse(m.blocks(bili("d"), null))
    }

    @Test fun groupAllEntryCoversItsMembers() {
        val all = listOf(
            Category("2:0", "全部", "网游"), Category("2:86", "英雄联盟", "网游"), Category("3:35", "王者荣耀", "手游"),
        )
        val block = groupBlock(SourceId.BILI_LIVE, all[0], all, isAll = true)
        assertEquals("网游", block.title)
        val m = BlockMatcher(BlockRules(categories = listOf(block)))
        assertTrue(m.blocks(VideoItem(SourceId.BILI_LIVE, "1", "t", category = Category("2:86", "英雄联盟", "网游")), null))
        assertFalse(m.blocks(VideoItem(SourceId.BILI_LIVE, "2", "t", category = Category("3:35", "王者荣耀", "手游")), null))
        // A single area blocks only itself.
        assertEquals(setOf("3:35"), groupBlock(SourceId.BILI_LIVE, all[2], all, isAll = false).keys)
    }

    @Test fun parentGroupNameOnTheItemMatches() {
        val m = BlockMatcher(BlockRules(categories = listOf(BlockedCategory(SourceId.BILI_LIVE, "2:0", "网游", names = setOf("网游")))))
        assertTrue(m.blocks(VideoItem(SourceId.BILI_LIVE, "9", "t", category = Category("2:999", "新游戏", "网游")), null))
    }

    @Test fun keywordsMatchTitlesOnEveryPlatform() {
        fun hides(word: String, title: String, source: SourceId = SourceId.YOUTUBE) =
            BlockMatcher(BlockRules(keywords = listOf(word))).blocks(VideoItem(source, "x", title), null)
        assertTrue(hides("炉石", "【炉石传说】有些人开局就赢了"))
        assertTrue(hides("炉石", "炉 石 新版本", SourceId.BILI_LIVE))
        assertTrue(hides("ＲＯＢＬＯＸ", "Roblox THINK FAST"))
        // Latin words match whole words, also right beside Chinese text.
        assertFalse(hides("cat", "Education category"))
        assertTrue(hides("CS", "看CS比赛"))
        assertTrue(hides("brawl stars", "BRAWL  STARS news"))
        assertTrue(hides("c++", "Learn C++ fast"))
        assertFalse(hides(" ", "anything"))
        // The user's own files always show.
        assertFalse(hides("炉石", "炉石录像", SourceId.LOCAL))
    }

    @Test fun codecRoundTripsAndReadsTheOldCreatorArray() {
        val rules = BlockRules(
            creators = listOf(Creator(SourceId.BILIBILI, "1", "up")),
            videos = listOf(BlockedVideo(SourceId.YOUTUBE, "v", "title")),
            categories = listOf(BlockedCategory(SourceId.TWITCH, "Chess", "Chess")),
            keywords = listOf("炉石", "roblox"),
        )
        assertEquals(rules, BlockCodec.decode(BlockCodec.encode(rules)))
        val old = """[{"source":"BILIBILI","id":"7","name":"someone"}]"""
        assertEquals(BlockRules(creators = listOf(Creator(SourceId.BILIBILI, "7", "someone"))), BlockCodec.decode(old))
    }

    @Test fun biliArchiveCategoryPrefersTheCurrentZoneIds() {
        assertEquals(Category("2094", "科学科普"), BiliZones.category(JSONObject("""{"tid":232,"tname":"科工机械","tidv2":2094,"tnamev2":"科学科普"}""")))
        assertEquals(Category("17", "单机游戏"), BiliZones.category(JSONObject("""{"tid":17,"tname":"单机游戏"}""")))
        assertEquals(Category("4", "游戏"), BiliZones.category(JSONObject("""{"typeid":4,"typename":"游戏"}""")))
        assertNull(BiliZones.category(JSONObject("{}")))
        val zones = listOf(BiliZones.Zone(1011, "知识", "k", listOf(BiliZones.Zone(2094, "科学科普", "s"))))
        assertEquals("知识" to "科学科普", BiliZones.locate(zones, 2094)?.let { (z, s) -> z.name to s?.name })
    }

    @Test fun liveRoomsCarryTheirArea() {
        val room = JSONObject("""{"roomid":5,"uname":"a","title":"t","area_v2_id":878,"area_v2_name":"三角洲行动","area_v2_parent_id":2,"area_v2_parent_name":"网游"}""")
        assertEquals(Category("2:878", "三角洲行动", "网游"), BiliLiveParse.area(room))
        val rooms = DouyuParse.parseListPage("""{"error":0,"data":{"rl":[{"type":1,"rid":9,"rn":"r","nn":"n","ol":3,"cid2":1,"c2name":"英雄联盟"}]}}""")
        assertEquals(Category("2_1", "英雄联盟"), rooms.single().category)
    }
}
