package com.yinjue.music

import com.yinjue.music.data.remote.DiscoverParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 发现页解析器单测。
 * 用真实接口返回结构的精简样本，锁住字段映射和 http→https 升级。
 */
class DiscoverParserTest {

    @Test
    fun `每日推荐 解析出歌曲并补全播放链接`() {
        val json = """{"code":200,"data":{"dailySongs":[
            {"name":"绝对占有，相对自由","id":29431061,
             "ar":[{"name":"陈粒"}],"al":{"picUrl":"http://p3.music.126.net/abc.jpg"}}
        ]}}"""
        val list = DiscoverParser.dailySongs(json)
        assertEquals(1, list.size)
        val s = list[0]
        assertEquals("29431061", s.id)
        assertEquals("绝对占有，相对自由", s.title)
        assertEquals("陈粒", s.author)
        assertTrue("封面应升级为 https", s.pic.startsWith("https://"))
        assertTrue("播放链接应带 auth", s.url.contains("type=url") && s.url.contains("auth="))
        assertTrue("歌词链接应带 auth", s.lrc.contains("type=lrc") && s.lrc.contains("auth="))
        assertEquals("netease", s.server)
    }

    @Test
    fun `推荐新歌 从嵌套song结构取值`() {
        val json = """{"code":200,"result":[{"id":3462903358,"name":"成全","song":{"name":"成全","artists":[{"name":"江辰"}],"album":{"picUrl":"http://p4.music.126.net/x.jpg"}}}]}"""
        val list = DiscoverParser.newSongs(json)
        assertEquals(1, list.size)
        assertEquals("3462903358", list[0].id)
        assertEquals("成全", list[0].title)
        assertEquals("江辰", list[0].author)
        assertTrue(list[0].pic.startsWith("https://"))
    }

    @Test
    fun `播客节目 用mainSong的id作为播放id`() {
        val json = """{"code":200,"result":[{"name":"外层节目","picUrl":"","program":{"name":"呼吸练习","coverUrl":"http://p4.music.126.net/c.jpg","dj":{"nickname":"黄执中"},"mainSong":{"id":3470330018,"name":"呼吸练习"}}}]}"""
        val list = DiscoverParser.podcastPrograms(json)
        assertEquals(1, list.size)
        assertEquals("3470330018", list[0].id)
        assertEquals("呼吸练习", list[0].title)
        assertEquals("黄执中", list[0].author)
        assertTrue(list[0].pic.startsWith("https://"))
    }

    @Test
    fun `播客分类 解析id与图标并升级https`() {
        val json = """{"code":200,"categories":[
            {"id":3,"name":"情感","pic56x56Url":"http://p4.music.126.net/a.jpg"},
            {"id":10001,"name":"有声书","pic56x56Url":"https://p3.music.126.net/b.jpg"}
        ]}"""
        val list = DiscoverParser.podcastCategories(json)
        assertEquals(2, list.size)
        assertEquals("3", list[0].id)
        assertEquals("情感", list[0].name)
        assertTrue(list[0].pic.startsWith("https://"))
        assertEquals("10001", list[1].id)
    }

    @Test
    fun `分类下电台 解析节目数`() {
        val json = """{"code":200,"djRadios":[
            {"id":344815055,"name":"龟龟碎碎念","picUrl":"http://p4.music.126.net/r.jpg","desc":"翻唱","programCount":12}
        ]}"""
        val list = DiscoverParser.podcastRadios(json)
        assertEquals(1, list.size)
        assertEquals("344815055", list[0].id)
        assertEquals("龟龟碎碎念", list[0].name)
        assertEquals(12, list[0].programCount)
        assertTrue(list[0].pic.startsWith("https://"))
    }

    @Test
    fun `电台节目 dj字段为字符串时也能解析作者`() {
        // /dj/program 的 dj 是字符串，这是之前 parser 兼容两种形态的关键回归
        val json = """{"code":200,"programs":[
            {"name":"石家庄人","coverUrl":"http://p3.music.126.net/p.jpg","dj":"四十只烤翅","mainSong":{"id":1442398087,"name":"石家庄人"}}
        ]}"""
        val list = DiscoverParser.radioPrograms(json)
        assertEquals(1, list.size)
        assertEquals("1442398087", list[0].id)
        assertEquals("石家庄人", list[0].title)
        assertEquals("四十只烤翅", list[0].author)
        assertTrue(list[0].url.contains("type=url") && list[0].url.contains("auth="))
    }

    @Test
    fun `电台节目 dj字段为对象时取nickname`() {
        val json = """{"code":200,"programs":[
            {"name":"呼吸","coverUrl":"","dj":{"nickname":"黄执中"},"mainSong":{"id":3470330018,"name":"呼吸"}}
        ]}"""
        val list = DiscoverParser.radioPrograms(json)
        assertEquals(1, list.size)
        assertEquals("黄执中", list[0].author)
    }

    @Test
    fun `歌单详情解析出名称封面与曲目`() {
        val json = """{"code":200,"playlist":{
            "id":3778678,"name":"热歌榜","trackCount":2,"coverImgUrl":"http://p1.music.126.net/c.jpg",
            "tracks":[
                {"id":3472139655,"name":"因为你还喜欢","ar":[{"name":"知晏"}],"al":{"picUrl":"http://p4.music.126.net/a.jpg"}},
                {"id":1442398087,"name":"石家庄人","ar":[{"name":"张三"},{"name":"李四"}],"al":{"picUrl":""}}
            ]
        }}"""
        val p = DiscoverParser.playlistDetail(json)
        assertNotNull(p)
        p!!
        assertEquals("3778678", p.id)
        assertEquals("热歌榜", p.name)
        assertEquals(2, p.trackCount)
        assertTrue(p.coverUrl.startsWith("https://"))
        assertEquals(2, p.songs.size)
        assertEquals("3472139655", p.songs[0].id)
        assertEquals("因为你还喜欢", p.songs[0].title)
        assertEquals("知晏", p.songs[0].author)
        assertTrue(p.songs[0].pic.startsWith("https://"))
        assertTrue(p.songs[0].url.contains("type=url") && p.songs[0].url.contains("auth="))
        assertEquals("张三", p.songs[1].author)
    }

    @Test
    fun `歌单详情空或脏数据返回null`() {
        assertNull(DiscoverParser.playlistDetail("not a json"))
        assertNull(DiscoverParser.playlistDetail("""{"code":404,"message":"歌单不存在"}"""))
        assertNull(DiscoverParser.playlistDetail("""{"playlist":{"id":1,"name":"空歌单","tracks":[]}}"""))
        // 曲目里没有 id 的脏项被丢弃，全脏则视为空歌单
        assertNull(DiscoverParser.playlistDetail("""{"playlist":{"id":1,"name":"脏","tracks":[{"name":"无id"}]}}"""))
    }

    @Test
    fun `脏数据与异常结构 返回空列表而不抛异常`() {
        assertTrue(DiscoverParser.dailySongs("not a json").isEmpty())
        assertTrue(DiscoverParser.dailySongs("""{"code":301}""").isEmpty())
        assertTrue(DiscoverParser.newSongs("""{"result":"wrong type"}""").isEmpty())
        // 没有 id 的项应被丢弃
        val withBad = """{"data":{"dailySongs":[{"name":"无id"},{"name":"有id","id":1,"ar":[],"al":{}}]}}"""
        val list = DiscoverParser.dailySongs(withBad)
        assertEquals(1, list.size)
        assertEquals("1", list[0].id)

        assertTrue(DiscoverParser.podcastCategories("bad json").isEmpty())
        assertTrue(DiscoverParser.podcastRadios("""{"djRadios":"wrong"}""").isEmpty())
        assertTrue(DiscoverParser.radioPrograms("""{"code":301}""").isEmpty())
    }
}
