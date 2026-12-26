package app.pitstop.video

import app.pitstop.video.core.SourceId
import app.pitstop.video.core.VideoItem
import app.pitstop.video.live.DouyuParse
import app.pitstop.video.live.TwitchParse
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Categories, endless search and paging for Twitch and Douyu (trimmed real JSON, Nov 2026). */
class LiveAudioCategoriesTest {
    private val viewers: (Long) -> String = { "$it watching" }

    // --- Twitch ---

    @Test fun twitchCategories() {
        val games = JSONObject(
            """{"edges":[
              {"node":{"name":"Just Chatting","displayName":"Just Chatting","boxArtURL":"https://static-cdn.jtvnw.net/ttv-boxart/509658-144x192.jpg"}},
              {"node":{"name":"The Legend of Zelda: Ocarina of Time","displayName":"The Legend of Zelda: Ocarina of Time","boxArtURL":null}},
              {"node":{"name":null}}
            ]}""",
        )
        val cats = TwitchParse.categories(games)
        assertEquals(listOf("Just Chatting", "The Legend of Zelda: Ocarina of Time"), cats.map { it.key })
        assertEquals("https://static-cdn.jtvnw.net/ttv-boxart/509658-144x192.jpg", cats[0].thumbnailUrl)
        assertNull(cats[1].thumbnailUrl)
        assertNull(cats[0].group)
    }

    @Test fun twitchCategoryQueryUsesLanguageVariable() {
        val top = TwitchParse.gameStreamsQuery("Fortnite", first = 100)
        assertFalse(top.getJSONObject("variables").has("langs"))
        assertTrue(top.getString("query").contains("streams(first:100,"))
        val es = TwitchParse.gameStreamsQuery("Fortnite", "ES", first = 100)
        assertEquals("ES", es.getJSONObject("variables").getJSONArray("langs").getString(0))
        assertTrue(es.getString("query").contains("broadcasterLanguages:${'$'}langs"))
    }

    @Test fun twitchCategoryPaging() {
        assertEquals(1, TwitchParse.nextCategoryPage(0, 97))
        assertNull(TwitchParse.nextCategoryPage(0, 12)) // small category: the top page had them all
        assertEquals(5, TwitchParse.nextCategoryPage(4, 0)) // empty language: go on
        assertNull(TwitchParse.nextCategoryPage(TwitchParse.LANGUAGES.size, 50))
    }

    @Test fun twitchSearchCursor() {
        val page = JSONObject(
            """{"channels":{"cursor":"NTA=","pageInfo":{"hasNextPage":true},"edges":[
              {"item":{"login":"clintstevens","displayName":"ClintStevens","stream":{"title":"New Zelda 100% Slowrun",
                "viewersCount":4598,"previewImageURL":"https://static-cdn.jtvnw.net/previews-ttv/live_user_clintstevens-440x248.jpg"}}}
            ]}}""",
        )
        assertEquals("NTA=", TwitchParse.searchCursor(page))
        assertEquals(listOf("clintstevens"), TwitchParse.searchResults(page, viewers).map { it.id })
        val last = JSONObject("""{"channels":{"cursor":"MTAw","pageInfo":{"hasNextPage":false},"edges":[]}}""")
        assertNull(TwitchParse.searchCursor(last))
        val q = TwitchParse.searchQuery("zelda", "NTA=")
        assertEquals("NTA=", q.getJSONObject("variables").getString("c"))
        assertEquals("", TwitchParse.searchQuery("zelda").getJSONObject("variables").getString("c"))
    }

    @Test fun twitchSuggestions() {
        val s = JSONObject(
            """{"edges":[{"node":{"text":"Minecraft"}},{"node":{"text":"Minecraft Dungeons"}},
              {"node":{"text":"minecraft"}},{"node":{"text":"minecraft drops"}},{"node":{"text":null}}]}""",
        )
        assertEquals(listOf("Minecraft", "Minecraft Dungeons", "minecraft drops"), TwitchParse.suggestions(s))
    }

    // --- Douyu ---

    private val douyuCates = """{"code":0,"data":{
        "cate1Info":[{"cate1Id":1,"cate1Name":"网游竞技","shortName":"PCgame"},{"cate1Id":2,"cate1Name":"娱乐天地","shortName":"yl"}],
        "cate2Info":[
          {"cate1Id":1,"cate2Id":1,"cate2Name":"英雄联盟","shortName":"LOL","pic":"https://sta-op.douyucdn.cn/dycatr/f72e.png",
           "icon":"https://sta-op.douyucdn.cn/dycatr/1de1.png","smallIcon":"https://sta-op.douyucdn.cn/dycatr/e2c1.png","count":93,"isVertical":0},
          {"cate1Id":9,"cate2Id":1092,"cate2Name":"DNF手游","shortName":"mdnf","icon":"https://sta-op.douyucdn.cn/dycatr/8ac8.png","count":4},
          {"cate1Id":2,"cate2Id":208,"cate2Name":"一起看","shortName":"yqk","pic":"//sta-op.douyucdn.cn/dycatr/aa.png","icon":"","count":916},
          {"cate1Id":1,"cate2Id":181,"cate2Name":"王者荣耀","shortName":"wzry","icon":"https://sta-op.douyucdn.cn/dycatr/wz.png","count":400}]}}"""

    @Test fun douyuCategories() {
        val cats = DouyuParse.parseCategories(douyuCates) { "全部$it" }
        assertEquals(listOf("1_1", "2_181", "2_1", "1_2", "2_208"), cats.map { it.key })
        assertEquals("全部网游竞技", cats[0].title)
        assertEquals("网游竞技", cats[1].group)
        assertEquals("王者荣耀", cats[1].title)
        assertEquals("https://sta-op.douyucdn.cn/dycatr/1de1.png", cats[2].thumbnailUrl)
        assertEquals("https://sta-op.douyucdn.cn/dycatr/aa.png", cats[4].thumbnailUrl) // icon empty → pic
        assertTrue(cats.all { DouyuParse.isCategoryKey(it.key) })
        assertFalse(DouyuParse.isCategoryKey("3_1"))
        assertFalse(DouyuParse.isCategoryKey("2_../x"))
        assertEquals("/gapi/rkc/directory/mixList/2_208/3", DouyuParse.directoryPath("2_208", 3))
    }

    @Test fun douyuDirectoryPaging() {
        val json = """{"code":0,"msg":"","data":{"ct":{},"pgcnt":8,"rl":[{"type":1,"rid":4549169,"rn":"一起看电影",
            "nn":"某主播","ol":12345,"rs16":"https://rpic.douyucdn.cn/live-cover/a.jpg/dy1"}]}}"""
        assertEquals(8, DouyuParse.pageCount(json))
        assertEquals(1, DouyuParse.parseListPage(json).size)
        assertEquals(2, DouyuParse.nextPage(1, 120, 8, 150))
        assertNull(DouyuParse.nextPage(8, 120, 8, 150))
        assertNull(DouyuParse.nextPage(3, 0, 8, 150))
        assertEquals(4, DouyuParse.nextPage(3, 20, 0, 150)) // page count unknown: go on until empty
        assertNull(DouyuParse.nextPage(150, 20, 0, 150))
    }

    @Test fun douyuSearchTotal() {
        val json = """{"error":0,"msg":"请求成功","data":{"pageSize":20,"relateShow":[],"total":272}}"""
        assertEquals(272, DouyuParse.searchTotal(json))
    }
}
