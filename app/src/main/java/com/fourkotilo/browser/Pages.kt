package com.fourkotilo.browser

import android.net.Uri
import android.os.Build
import android.text.Html
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Hit(val url: String, val title: String, val snip: String)
data class Img(val thumb: String, val full: String, val title: String)

object Pages {
    const val HOST = "4kotilo.local"
    private const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    private val DOT = RegexOption.DOT_MATCHES_ALL

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    fun http(url: String, post: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept-Language", "uk,ru;q=0.8,en;q=0.6")
        if (post != null) {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write(post.toByteArray()) }
        }
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    @Suppress("DEPRECATION")
    private fun clean(s: String): String {
        val t = s.replace(Regex("<[^>]+>"), "")
        val r = if (Build.VERSION.SDK_INT >= 24) Html.fromHtml(t, Html.FROM_HTML_MODE_LEGACY) else Html.fromHtml(t)
        return r.toString().trim()
    }

    private fun host(u: String) = Uri.parse(u).host?.removePrefix("www.") ?: u

    // ---------- search sources ----------
    private val reA = Regex("""class="result__a"[^>]*href="([^"]+)"[^>]*>(.*?)</a>""", DOT)
    private val reS = Regex("""class="result__snippet"[^>]*>(.*?)</a>""", DOT)

    private fun ddg(q: String, p: Int): List<Hit> {
        val off = (p - 1) * 30
        var post = "q=" + enc(q) + "&b=&kl=wt-wt"
        if (off > 0) post += "&s=$off&dc=${off + 1}&v=l&o=json&api=d.js"
        val html = http("https://html.duckduckgo.com/html/", post)
        val out = ArrayList<Hit>()
        for (chunk in html.split("class=\"result results_links").drop(1)) {
            if (chunk.contains("result--ad")) continue
            val m = reA.find(chunk) ?: continue
            var href = m.groupValues[1].replace("&amp;", "&")
            if (href.startsWith("//")) href = "https:$href"
            val real = Uri.parse(href).getQueryParameter("uddg") ?: href
            if (!real.startsWith("http")) continue
            val snip = reS.find(chunk)?.let { clean(it.groupValues[1]) } ?: ""
            out.add(Hit(real, clean(m.groupValues[2]), snip))
        }
        return out
    }

    private val reM = Regex("""<a[^>]*?href="(https?://[^"]+)"[^>]*>(.*?)</a>""", DOT)
    private val reMs = Regex("""<p class="s">(.*?)</p>""", DOT)

    private fun mojeek(q: String, p: Int): List<Hit> {
        val html = http("https://www.mojeek.com/search?q=" + enc(q) + "&s=" + ((p - 1) * 10 + 1))
        val out = ArrayList<Hit>()
        for (chunk in html.split("<h2>").drop(1)) {
            val m = reM.find(chunk) ?: continue
            val t = clean(m.groupValues[2])
            if (t.isBlank()) continue
            val snip = reMs.find(chunk)?.let { clean(it.groupValues[1]) } ?: ""
            out.add(Hit(m.groupValues[1].replace("&amp;", "&"), t, snip))
        }
        return out
    }

    private fun knowledge(q: String): String {
        if (q.trim().split(" ").size > 5) return ""
        try {
            val j = JSONObject(http("https://api.duckduckgo.com/?format=json&no_html=1&skip_disambig=1&q=" + enc(q)))
            val ab = j.optString("AbstractText")
            if (ab.isNotBlank()) {
                var img = j.optString("Image")
                if (img.startsWith("/")) img = "https://duckduckgo.com$img"
                return card(j.optString("Heading"), ab, j.optString("AbstractURL"), img, j.optString("AbstractSource"))
            }
            val ans = j.optString("Answer")
            if (ans.isNotBlank()) return card("Відповідь", ans, "", "", "")
        } catch (e: Exception) { }
        try {
            val j = JSONObject(http("https://uk.wikipedia.org/api/rest_v1/page/summary/" + enc(q.trim()).replace("+", "_")))
            val ex = j.optString("extract")
            if (j.optString("type") == "standard" && ex.isNotBlank()) {
                val img = j.optJSONObject("thumbnail")?.optString("source") ?: ""
                val url = j.optJSONObject("content_urls")?.optJSONObject("mobile")?.optString("page") ?: ""
                return card(j.optString("title"), ex, url, img, "Вікіпедія")
            }
        } catch (e: Exception) { }
        return ""
    }

    private fun card(title: String, text: String, url: String, img: String, src: String): String {
        val t = if (text.length > 480) text.substring(0, 480).trimEnd() + "…" else text
        return "<div class=\"kc\">" +
            (if (img.isNotBlank()) "<img class=\"kimg\" src=\"${esc(img)}\">" else "") +
            "<div class=\"kh\">${esc(title)}</div><div class=\"kt\">${esc(t)}</div>" +
            (if (url.isNotBlank()) "<a class=\"ks\" href=\"${esc(url)}\">${esc(if (src.isBlank()) "Докладніше" else src)} ›</a>" else "") +
            "<div style=\"clear:both\"></div></div>"
    }

    private val reBt = Regex("""<h2[^>]*>\s*<a[^>]*href="([^"]+)"[^>]*>(.*?)</a>""", DOT)
    private val reBp = Regex("""<p[^>]*>(.*?)</p>""", DOT)

    private fun bingUrl(h: String): String {
        val href = h.replace("&amp;", "&")
        val u = Uri.parse(href)
        if ((u.host ?: "").endsWith("bing.com") && (u.path ?: "").startsWith("/ck/")) {
            val v = u.getQueryParameter("u")
            if (v != null && v.length > 2) try {
                return String(android.util.Base64.decode(v.substring(2), android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING))
            } catch (e: Exception) { }
        }
        return href
    }

    private fun bing(q: String, p: Int): List<Hit> {
        val html = http("https://www.bing.com/search?setlang=uk&mkt=uk-UA&q=" + enc(q) + "&first=" + ((p - 1) * 10 + 1))
        val out = ArrayList<Hit>()
        for (chunk in html.split("class=\"b_algo\"").drop(1)) {
            val m = reBt.find(chunk) ?: continue
            val url = bingUrl(m.groupValues[1])
            if (!url.startsWith("http")) continue
            val t = clean(m.groupValues[2])
            if (t.isBlank()) continue
            val sn = reBp.find(chunk.substring(m.range.last))?.let { clean(it.groupValues[1]) } ?: ""
            out.add(Hit(url, t, sn))
        }
        return out
    }

    private val reLl = Regex("""<a[^>]*href="([^"]+)"[^>]*class=['"]result-link['"][^>]*>(.*?)</a>""", DOT)
    private val reLs = Regex("""class=['"]result-snippet['"][^>]*>(.*?)</td>""", DOT)

    private fun ddgLite(q: String, p: Int): List<Hit> {
        if (p > 1) return emptyList()
        val html = http("https://lite.duckduckgo.com/lite/", "q=" + enc(q) + "&kl=wt-wt")
        val sn = reLs.findAll(html).toList()
        val out = ArrayList<Hit>()
        for (m in reLl.findAll(html)) {
            var href = m.groupValues[1].replace("&amp;", "&")
            if (href.startsWith("//")) href = "https:$href"
            val real = Uri.parse(href).getQueryParameter("uddg") ?: href
            if (!real.startsWith("http")) continue
            val s2 = sn.firstOrNull { it.range.first > m.range.last }?.let { clean(it.groupValues[1]) } ?: ""
            out.add(Hit(real, clean(m.groupValues[2]), s2))
        }
        return out
    }

    private fun wiki(q: String, p: Int): List<Hit> {
        if (p > 1) return emptyList()
        for (lang in listOf("uk", "en")) {
            try {
                val a = JSONObject(http("https://$lang.wikipedia.org/w/api.php?action=query&list=search&srlimit=10&format=json&srsearch=" + enc(q)))
                    .getJSONObject("query").getJSONArray("search")
                if (a.length() > 0) return (0 until a.length()).map {
                    val o = a.getJSONObject(it)
                    val t = o.getString("title")
                    Hit("https://$lang.wikipedia.org/wiki/" + enc(t.replace(" ", "_")), t, clean(o.optString("snippet")))
                }
            } catch (e: Exception) { }
        }
        return emptyList()
    }

    private fun fallbackPage(q: String) =
        "<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>" +
            "<style>body{background:#020a05;color:#00ff66;font-family:monospace;text-align:center;padding-top:30vh}</style></head><body>0101 …" +
            "<script>location.replace('https://www.google.com/search?hl=uk&q=" + enc(q) + "')</script></body></html>"

    const val FALLBACK = "<!--fallback-->"
    const val EMPTY = "<!--empty-->"

    private fun webBody(q: String, p: Int): String {
        var kc = ""
        val th = if (p == 1) Thread { kc = try { knowledge(q) } catch (e: Exception) { "" } }.also { it.start() } else null
        var res: List<Hit> = emptyList()
        for (src in listOf(this::bing, this::ddgLite, this::ddg, this::mojeek, this::wiki)) {
            res = try { src(q, p) } catch (e: Exception) { emptyList() }
            if (res.isNotEmpty()) break
        }
        th?.join(6000)
        if (res.isEmpty()) {
            if (p > 1) return "<p class=\"note\">Більше результатів немає</p>"
            return if (kc.isEmpty()) FALLBACK else kc + empty(q)
        }
        val sb = StringBuilder(kc)
        res.forEachIndexed { i, r ->
            val h = host(r.url)
            sb.append("<div class=\"res\" style=\"animation-delay:${i * 40}ms\"><div class=\"u\"><img src=\"https://icons.duckduckgo.com/ip3/$h.ico\" onerror=\"this.style.visibility='hidden'\"><span>${esc(h)}</span></div>")
            sb.append("<a class=\"t\" href=\"${esc(r.url)}\">${esc(r.title)}</a>")
            if (r.snip.isNotBlank()) sb.append("<p>${esc(r.snip)}</p>")
            sb.append("</div>")
        }
        if (res.size >= 7) sb.append("<a class=\"more\" href=\"/s?q=${enc(q)}&amp;t=web&amp;p=${p + 1}\">Ще результати ↓</a>")
        return sb.toString()
    }

    private fun empty(q: String) =
        EMPTY + "<div class=\"res\"><a class=\"t\" href=\"#\">Нічого не знайдено</a><p>Перевір інтернет або спробуй інший запит. Можна відкрити в іншій системі:</p>" +
            "<p><a class=\"ks\" href=\"https://www.google.com/search?q=${enc(q)}\">Google</a> &nbsp; " +
            "<a class=\"ks\" href=\"https://www.bing.com/search?q=${enc(q)}\">Bing</a> &nbsp; " +
            "<a class=\"ks\" href=\"https://duckduckgo.com/?q=${enc(q)}\">DuckDuckGo</a></p></div>"

    private fun images(q: String): List<Img> {
        val out = ArrayList<Img>()
        try {
            val a = JSONObject(http("https://api.openverse.org/v1/images/?page_size=30&q=" + enc(q))).getJSONArray("results")
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val full = o.optString("url")
                val th = o.optString("thumbnail").ifBlank { full }
                if (th.isNotBlank()) out.add(Img(th, full, o.optString("title")))
            }
        } catch (e: Exception) { }
        if (out.isEmpty()) try {
            val pages = JSONObject(http("https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrlimit=30&prop=imageinfo&iiprop=url&iiurlwidth=400&format=json&gsrsearch=" + enc(q)))
                .optJSONObject("query")?.optJSONObject("pages")
            if (pages != null) for (k in pages.keys()) {
                val ii = pages.getJSONObject(k).optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
                val full = ii.optString("url")
                if (Regex("(?i)\\.(jpe?g|png|webp|gif)$").containsMatchIn(full))
                    out.add(Img(ii.optString("thumburl").ifBlank { full }, full, pages.getJSONObject(k).optString("title").removePrefix("File:")))
            }
        } catch (e: Exception) { }
        return out
    }

    private fun imagesBody(q: String): String {
        val l = images(q)
        if (l.isEmpty()) return empty(q)
        val sb = StringBuilder("<div class=\"grid\">")
        for (im in l) sb.append("<a href=\"${esc(im.full)}\"><img loading=\"lazy\" src=\"${esc(im.thumb)}\" alt=\"${esc(im.title)}\"></a>")
        sb.append("</div><p class=\"note\">Джерело: Openverse / Wikimedia Commons</p>")
        return sb.toString()
    }

    private val reItem = Regex("<item>(.*?)</item>", DOT)
    private fun tag(s: String, t: String) = Regex("<$t[^>]*>(.*?)</$t>", DOT).find(s)?.groupValues?.get(1)?.replace("<![CDATA[", "")?.replace("]]>", "") ?: ""

    private fun rss(xml: String, sb: StringBuilder): Int {
        var i = 0
        for (m in reItem.findAll(xml)) {
            if (i >= 30) break
            val item = m.groupValues[1]
            val title = clean(tag(item, "title"))
            val link = tag(item, "link").trim()
            if (title.isBlank() || link.isBlank()) continue
            val src = clean(tag(item, "source"))
            val date = tag(item, "pubDate").take(16)
            sb.append("<div class=\"res\" style=\"animation-delay:${i * 35}ms\"><div class=\"u\"><span>${esc(src)}</span><span style=\"color:#6fa085\">${esc(date)}</span></div><a class=\"t\" href=\"${esc(link)}\">${esc(title)}</a></div>")
            i++
        }
        return i
    }

    private fun newsBody(q: String): String {
        val sb = StringBuilder()
        var n = 0
        try { n = rss(http("https://news.google.com/rss/search?hl=uk&gl=UA&ceid=UA:uk&q=" + enc(q)), sb) } catch (e: Exception) { }
        if (n == 0) try { n = rss(http("https://www.bing.com/news/search?format=rss&setmkt=uk-UA&q=" + enc(q)), sb) } catch (e: Exception) { }
        return if (n == 0) empty(q) else sb.toString()
    }

    // ---------- pages ----------
    fun searchHtml(q: String, t: String, p: Int): Pair<String, Boolean> {
        val body = try {
            when (t) { "img" -> imagesBody(q); "news" -> newsBody(q); else -> webBody(q, p) }
        } catch (e: Exception) { FALLBACK }
        if (body == FALLBACK) return Pair(fallbackPage(q), false)
        fun tab(label: String, key: String, href: String) =
            "<a href=\"$href\" class=\"${if (t == key) "on" else ""}\">$label</a>"
        val eq = enc(q)
        val tabs = tab("Усе", "web", "/s?q=$eq&amp;t=web") + tab("Зображення", "img", "/s?q=$eq&amp;t=img") +
            tab("Новини", "news", "/s?q=$eq&amp;t=news") + tab("Відео", "vid", "https://m.youtube.com/results?search_query=$eq")
        return Pair("<!doctype html><html lang=\"uk\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<meta name=\"color-scheme\" content=\"dark\"><title>${esc(q)}</title><style>$CSS</style></head><body><div class=\"orb o1\"></div><div class=\"orb o2\"></div><main>" +
            "<form class=\"sb\" action=\"/s\"><input name=\"q\" value=\"${esc(q)}\" autocomplete=\"off\"><input type=\"hidden\" name=\"t\" value=\"${esc(t)}\"><button>Знайти</button></form>" +
            "<nav class=\"tabs\">$tabs</nav>$body</main>$LITEJS</body></html>", !body.contains(EMPTY))
    }

    private val tiles = listOf(
        "Google" to "google.com", "YouTube" to "youtube.com", "Вікіпедія" to "uk.wikipedia.org", "Gmail" to "mail.google.com",
        "Facebook" to "facebook.com", "Instagram" to "instagram.com", "Telegram" to "web.telegram.org", "Карти" to "maps.google.com",
        "OLX" to "olx.ua", "Rozetka" to "rozetka.com.ua", "Укрінформ" to "ukrinform.ua", "Переклад" to "translate.google.com"
    )
    private val chips = listOf("Погода", "Курс валют", "Новини України", "Розклад транспорту", "Рецепти")

    fun homeHtml(): String {
        val t = tiles.joinToString("") { (n, d) ->
            "<a class=\"tile\" href=\"https://$d\"><i><img src=\"https://icons.duckduckgo.com/ip3/$d.ico\" onerror=\"this.style.visibility='hidden'\"></i><span>$n</span></a>"
        }
        val c = chips.joinToString("") { "<a href=\"/s?q=${enc(it)}&amp;t=web\">${esc(it)}</a>" }
        return "<!doctype html><html lang=\"uk\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<meta name=\"color-scheme\" content=\"dark\"><title>4KOTILO</title><style>$CSS</style></head><body><canvas id=\"rain\"></canvas><div class=\"orb o1\"></div><div class=\"orb o2\"></div><main>" +
            "<div class=\"hero\"><div class=\"logo\">4KOTILO</div><div class=\"tag\">ШВИДКИЙ · ПРОСТИЙ · ЛЕГКИЙ</div><div class=\"gr\" id=\"g\"></div></div>" +
            "<form class=\"sb\" action=\"/s\"><input name=\"q\" placeholder=\"Шукай у мережі…\" autocomplete=\"off\"><input type=\"hidden\" name=\"t\" value=\"web\"><button>Знайти</button></form>" +
            "<nav class=\"tabs chips\">$c</nav><div class=\"tiles\">$t</div>" +
            "<div class=\"foot\">01010101 // BROWSE LIGHT</div></main>" +
            "<script>(function(){var h=new Date().getHours();var g=h<5?'Доброї ночі':h<12?'Доброго ранку':h<18?'Доброго дня':'Доброго вечора';document.getElementById('g').textContent=g+'. Що шукаємо?';})();" + RAIN + "</script>" + LITEJS + "</body></html>"
    }


    const val RAIN = "var c=document.getElementById('rain'),x=c.getContext('2d'),fs=16,cols,dr;function rs(){c.width=innerWidth;c.height=innerHeight;cols=Math.floor(c.width/fs);dr=[];for(var i=0;i<cols;i++)dr[i]=Math.random()*c.height/fs;}rs();setInterval(function(){if(document.hidden)return;x.fillStyle='rgba(2,10,5,.14)';x.fillRect(0,0,c.width,c.height);x.fillStyle='#00ff66';x.font=fs+'px monospace';for(var i=0;i<cols;i++){x.fillText(Math.random()<.5?'0':'1',i*fs,dr[i]*fs);if(dr[i]*fs>c.height&&Math.random()>.975)dr[i]=0;dr[i]++;}},80);"
    const val LITEJS = ""

    const val READER_JS = """(function(){var best=document.querySelector('article')||document.querySelector('main');var mx=0;if(!best){document.querySelectorAll('div,section').forEach(function(e){var n=e.querySelectorAll(':scope>p').length;if(n>mx){mx=n;best=e;}});}if(!best)best=document.body;var out=document.createElement('div');out.id='k-reader';var h=document.createElement('h1');h.textContent=document.title;out.appendChild(h);best.querySelectorAll('h1,h2,h3,p,blockquote,li,pre').forEach(function(e){var t=(e.innerText||'').trim();if(t.length<2)return;var tg=e.tagName.toLowerCase();var n=document.createElement(tg==='li'?'p':tg);n.textContent=(tg==='li'?'• ':'')+t;out.appendChild(n);});var st='body{background:#020a05;color:#d6ffe6;font:19px/1.75 Georgia,serif;margin:0}#k-reader{max-width:680px;margin:0 auto;padding:18px 18px 60px}h1,h2,h3{font-family:monospace;color:#00ff66;line-height:1.3}h1{font-size:25px;border-bottom:1px solid #0b5a2a;padding-bottom:10px}blockquote{border-left:3px solid #00ff66;margin:0;padding-left:14px;color:#9fcfb2}';document.head.innerHTML='<meta name=viewport content="width=device-width,initial-scale=1"><style>'+st+'</style>';document.body.className='';document.body.removeAttribute('style');document.body.innerHTML='';document.body.appendChild(out);window.scrollTo(0,0);})();"""

    private const val CSS = """
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
html,body{margin:0;background:#020a05;color:#d6ffe6;font-family:Roboto,'Segoe UI',sans-serif}
body{min-height:100vh;overflow-x:hidden}
.orb{position:fixed;border-radius:50%;filter:blur(70px);opacity:.42;z-index:0;pointer-events:none}
.o1{width:300px;height:300px;background:#00ff66;top:-100px;left:-90px;animation:fl 14s ease-in-out infinite alternate}
.o2{width:330px;height:330px;background:#9dff00;bottom:-110px;right:-100px;animation:fl 17s ease-in-out infinite alternate-reverse}
@keyframes fl{to{transform:translate(50px,40px) scale(1.15)}}
main{position:relative;z-index:1;max-width:760px;margin:0 auto;padding:14px 14px 50px}
.sb{display:flex;gap:8px;padding:5px;border-radius:30px;border:2px solid transparent;background:linear-gradient(#06150c,#06150c) padding-box,linear-gradient(90deg,#00ff66,#9dff00) border-box;box-shadow:0 0 26px rgba(0,255,102,.18)}
.sb input[name=q]{flex:1;min-width:0;background:transparent;border:0;outline:0;color:#fff;font-size:16px;padding:10px 14px}
.sb button{border:0;border-radius:24px;padding:0 18px;font-weight:700;font-size:15px;color:#020a05;background:linear-gradient(90deg,#00ff66,#9dff00)}
.tabs{display:flex;gap:8px;overflow-x:auto;margin:14px 0 6px;padding-bottom:4px;scrollbar-width:none}
.tabs::-webkit-scrollbar{display:none}
.tabs a{white-space:nowrap;padding:8px 16px;border-radius:20px;background:rgba(255,255,255,.06);color:#9fcfb2;text-decoration:none;font-size:14px;border:1px solid rgba(255,255,255,.08)}
.tabs a.on{color:#020a05;font-weight:700;background:linear-gradient(90deg,#00ff66,#9dff00);border-color:transparent}
.res{margin:12px 0;padding:14px 16px;border-radius:18px;background:rgba(255,255,255,.05);border:1px solid rgba(255,255,255,.08);animation:up .45s both}
@keyframes up{from{opacity:0;transform:translateY(12px)}}
.res .u{display:flex;align-items:center;gap:8px;font-size:12.5px;color:#3ddc84;margin-bottom:6px;overflow:hidden}
.res .u img{width:18px;height:18px;border-radius:5px;background:#0d2417}
.res .u span{white-space:nowrap;text-overflow:ellipsis;overflow:hidden}
.res a.t{display:block;color:#8dffbd;font-size:18px;line-height:1.3;font-weight:600;text-decoration:none}
.res p{margin:7px 0 0;color:#9bbba8;font-size:14.5px;line-height:1.5}
.kc{margin:14px 0;padding:16px;border-radius:20px;border:1px solid rgba(255,255,255,.1);border-left:4px solid #00ff66;background:linear-gradient(135deg,rgba(0,255,102,.10),rgba(157,255,0,.10))}
.kimg{float:right;width:88px;height:88px;object-fit:cover;border-radius:14px;margin:0 0 8px 12px}
.kh{font-size:20px;font-weight:800;margin-bottom:6px}
.kt{font-size:14.5px;line-height:1.55;color:#cfeedd}
.ks{display:inline-block;margin-top:8px;color:#00ff66;text-decoration:none;font-weight:600;font-size:14px}
.more{display:block;text-align:center;margin:22px 0;padding:14px;border-radius:16px;color:#d6ffe6;text-decoration:none;font-weight:600;border:1px solid rgba(255,255,255,.12);background:linear-gradient(90deg,rgba(0,255,102,.16),rgba(157,255,0,.16))}
.grid{columns:2;column-gap:10px;margin-top:10px}
.grid a{display:block;break-inside:avoid;margin-bottom:10px;border-radius:14px;overflow:hidden;background:#08170e;border:1px solid rgba(255,255,255,.07)}
.grid img{width:100%;display:block;min-height:60px}
.note{color:#5f8a70;font-size:12px;text-align:center}
.hero{text-align:center;padding:46px 0 24px}
.logo{font-family:monospace;font-size:46px;font-weight:900;letter-spacing:6px;background:linear-gradient(90deg,#00ff66,#9dff00,#00ff66);background-size:200% auto;-webkit-background-clip:text;-webkit-text-fill-color:transparent;color:transparent;animation:sh 5s linear infinite;filter:drop-shadow(0 0 14px rgba(0,255,102,.45))}
@keyframes sh{to{background-position:200% center}}
.tag{color:#78a98a;letter-spacing:7px;font-size:11px;margin-top:6px}
.gr{color:#7dffb0;font-size:14px;margin-top:16px}
.chips{justify-content:center;flex-wrap:wrap;overflow:visible}
.tiles{display:grid;grid-template-columns:repeat(4,1fr);gap:16px 10px;margin-top:26px}
.tile{display:flex;flex-direction:column;align-items:center;gap:7px;text-decoration:none;color:#b9e6cb;font-size:11.5px}
.tile i{width:58px;height:58px;border-radius:18px;display:flex;align-items:center;justify-content:center;background:rgba(255,255,255,.06);border:1px solid rgba(255,255,255,.1);box-shadow:0 6px 18px rgba(0,0,0,.35)}
.tile:active i{transform:scale(.93);border-color:#00ff66}
.tile img{width:30px;height:30px;border-radius:7px}
#rain{position:fixed;left:0;top:0;width:100%;height:100%;z-index:0;opacity:.32;pointer-events:none}
.foot{font-family:monospace;text-align:center;margin-top:46px;color:#9dff00;font-size:10.5px;letter-spacing:3px;opacity:.8}
"""
}