package com.armageddon.yonetici.ops

import com.armageddon.yonetici.data.HttpBad
import com.armageddon.yonetici.data.MiniServer
import com.armageddon.yonetici.data.Req
import com.armageddon.yonetici.data.Res
import com.armageddon.yonetici.data.upTo
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Uygulaması olmayan cihazdan (iPhone, bilgisayar) dosya alma: karşı taraf tarayıcıda bir sayfa açar, dosyayı oradan yollar.
 * Karekodda rastgele anahtar vardır; adresi elle yazan, ekrandaki dört haneli kodu girer. Dosya yine ancak ekrandan kabul edilince iner.
 */
class WebDrop(private val near: Nearby, private val device: String, private val ports: List<Int> = listOf(8080, 8088, Nearby.PORT + 1)) {
    private val key = Nearby.token()
    /** Elle yazan için kod. Yanlış denemeler birikirse değişir. */
    val code = MutableStateFlow(fresh())
    /** Açık kapı; kapalıyken 0. */
    val port = MutableStateFlow(0)
    @Volatile private var server: MiniServer? = null
    private var wrong = 0
    private val sure = ConcurrentHashMap.newKeySet<String>()

    @Synchronized fun start() { if (server != null) return; near.hold(ME); server = MiniServer(ports, null, "yakin-web", ::serve).start().also { port.value = it.port } }
    /** Süren aktarım bitene kadar bağlantı açık kalır, yeni istek alınmaz. */
    @Synchronized fun stop() {
        val s = server ?: return; server = null; port.value = 0
        Thread({ while (near.jobs.value.any { it.incoming && it.step.live }) Thread.sleep(400); s.stop(); near.release(ME) }, "yakin-web-kapat").start()
    }
    fun address(ip: String) = "$ip:${port.value}"
    fun url(ip: String) = "http://${address(ip)}/$key"

    private fun json(o: JSONObject) = Res(200, o.toString().toByteArray(), headers = CLOSED)
    private fun error(why: String) = JSONObject().put("error", why)

    private fun serve(r: Req): Res {
        val p = r.path.trim('/').split('/')
        val live = server != null
        if (p[0] == "" && r.method == "GET" && live) return page(r, null)
        if (p[0] == "kod" && r.method == "POST" && live) return json(enter(String(r.body.upTo(64)).trim()))
        if (!MessageDigest.isEqual(p[0].toByteArray(), key.toByteArray())) return Res(404, "404".toByteArray(), "text/plain")
        return when {
            p.size == 1 && r.method == "GET" && live -> page(r, key)
            p.getOrNull(1) == "sor" && r.method == "POST" && live -> ask(r)
            p.getOrNull(1) == "yukle" && r.method == "POST" -> near.webUpload(r)
            // Kopan yükleme yeniden denenmeden önce sorulur: karşı taraf iptal ettiyse sayfa bunu bilsin.
            p.getOrNull(1) == "var" -> Res(if (near.webAlive(r.ip, r.query["sessionId"])) 200 else 410)
            p.getOrNull(1) == "iptal" && r.method == "POST" -> { near.webCancel(r.ip, r.query["sessionId"]); Res(200) }
            else -> Res(404, "404".toByteArray(), "text/plain")
        }
    }

    private fun enter(c: String): JSONObject = synchronized(this) {
        if (MessageDigest.isEqual(c.toByteArray(), code.value.toByteArray())) { wrong = 0; return JSONObject().put("key", key) }
        Thread.sleep(300)
        if (++wrong >= 5) { wrong = 0; code.value = fresh() }
        error("code")
    }

    private fun ask(r: Req): Res {
        val list = try { JSONObject(String(r.body.upTo(4 shl 20))).getJSONObject("files") } catch (e: org.json.JSONException) { throw HttpBad(400, "json") }
        val offers = list.keys().asSequence().map { k -> val f = list.getJSONObject(k); Offer(k, f.optString("name"), f.optLong("size").coerceAtLeast(0), f.optString("type"), null, f.optLong("time")) }.toList()
        if (offers.isEmpty()) throw HttpBad(400, "empty")
        val who = browserName(r.headers["user-agent"].orEmpty())
        val a = Ask(Peer("", who ?: r.ip, "", if (who == "iPhone" || who == "Android") "mobile" else "desktop", r.ip, 0, false), false, offers, null, true)
        // Yanıt beklenirken Safari bağlantıyı 60 saniyede keser; arada boşluk yollanarak canlı tutulur. JSON baştaki boşluğu saymaz.
        return Res(200, headers = CLOSED, length = -1) { o ->
            var beat = System.nanoTime()
            val x = try {
                near.webAsk(r.ip, a, r.ip in sure) {
                    if (System.nanoTime() - beat > 5_000_000_000) { beat = System.nanoTime(); try { o.write(' '.code); o.flush() } catch (e: IOException) { return@webAsk true } }
                    r.gone(300)
                }.also { if (a.stay) sure += r.ip }
            } catch (e: HttpBad) { error(e.message.orEmpty()) }
            o.write(x.toString().toByteArray())
        }
    }

    private fun page(r: Req, key: String?): Res {
        val tr = r.headers["accept-language"].orEmpty().startsWith("tr", true); val nonce = Nearby.token()
        return Res(200, WebDropPage.html(device, key, tr, nonce).toByteArray(), "text/html; charset=utf-8", CLOSED + mapOf(
            "Content-Security-Policy" to "default-src 'none'; style-src 'unsafe-inline'; script-src 'nonce-$nonce'; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
            "Referrer-Policy" to "no-referrer", "X-Content-Type-Options" to "nosniff",
        ))
    }

    companion object {
        private const val ME = "tarayici"
        private val CLOSED = mapOf("Cache-Control" to "no-store")
        private fun fresh() = "%04d".format(SecureRandom().nextInt(10_000))
        /** Onay penceresinde görünecek ad. Tanınmazsa null; o zaman adres yazılır. */
        fun browserName(ua: String): String? = when {
            "iPhone" in ua -> "iPhone"; "iPad" in ua -> "iPad"; "Android" in ua -> "Android"; "Windows" in ua -> "Windows"
            "Macintosh" in ua -> "Mac"; "CrOS" in ua -> "Chromebook"; "Linux" in ua -> "Linux"; else -> null
        }
    }
}

/** Tarayıcıda açılan sayfa. Dışarıdan hiçbir şey yüklemez. */
internal object WebDropPage {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun words(tr: Boolean) = if (tr) mapOf(
        "sub" to "Seçtiğin dosyalar bu cihaza gider.", "pick" to "Dosya seç", "picksub" to "Fotoğraf, video ya da başka bir dosya", "code" to "Ekranda yazan 4 haneli kodu gir", "go" to "Devam", "badcode" to "Kod yanlış. Ekrandaki koda yeniden bak.",
        "wait" to "Karşı ekranda “Kabul et”e basılması bekleniyor…", "ready" to "Hazırlanıyor…", "done" to "Gönderildi", "refused" to "Karşı taraf kabul etmedi", "busy" to "Cihaz başka bir aktarımla meşgul. Biraz sonra yeniden dene.",
        "space" to "Cihazda yeterli yer yok", "stopped" to "Durduruldu", "failed" to "Gönderilemedi. Cihazda “Tarayıcıdan al” ekranı açık mı?", "cancel" to "İptal", "keep" to "Bitene kadar bu sayfa ve ekran açık kalsın.", "more" to "Yeni dosya seç", "part" to "# dosya gönderilemedi", "halt" to "Karşı taraf aktarımı durdurdu", "left" to "kaldı", "min" to "dk", "sec" to "sn", "files" to "dosya",
    ) else mapOf(
        "sub" to "The files you choose go to this device.", "pick" to "Choose files", "picksub" to "Photos, videos or any other file", "code" to "Enter the 4-digit code on the screen", "go" to "Continue", "badcode" to "Wrong code. Check the code on the screen again.",
        "wait" to "Waiting for “Accept” on the other screen…", "ready" to "Getting ready…", "done" to "Sent", "refused" to "The other side declined", "busy" to "The device is busy with another transfer. Try again shortly.",
        "space" to "Not enough space on the device", "stopped" to "Stopped", "failed" to "Couldn't send. Is “Receive from a browser” still open on the device?", "cancel" to "Cancel", "keep" to "Keep this page and the screen on until it finishes.", "more" to "Choose more files", "part" to "Files not sent: #", "halt" to "The other side stopped the transfer", "left" to "left", "min" to "min", "sec" to "s", "files" to "files",
    )
    fun html(device: String, key: String?, tr: Boolean, nonce: String): String {
        val w = words(tr); val t = JSONObject(w).toString().replace("<", "\\u003c")
        val body = if (key == null) """<p id="msg" role="status">${w["code"]}</p><form id="f"><input id="c" inputmode="numeric" pattern="[0-9]*" maxlength="4" autocomplete="off" aria-label="${w["code"]}" autofocus><button class="go">${w["go"]}</button></form>"""
        else """<p id="msg" role="status">${w["sub"]}</p><label class="pick" id="pick"><input type="file" id="in" multiple><b id="pb">${w["pick"]}</b><span>${w["picksub"]}</span></label>
<div id="run" hidden><div class="bar"><i id="bar"></i></div><p id="num"></p><p class="keep">${w["keep"]}</p><button id="stop">${w["cancel"]}</button></div><ul id="list"></ul>"""
        return """<!doctype html><html lang="${if (tr) "tr" else "en"}"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>${esc(device)}</title>
<style>:root{color-scheme:dark}*{box-sizing:border-box}[hidden]{display:none!important}body{margin:0;background:#05070d;color:#f2f5fb;font:17px/1.45 system-ui,sans-serif}main{max-width:560px;margin:0 auto;padding:36px 18px 60px}h1{font-size:25px;line-height:1.2;margin:0 0 6px;overflow-wrap:anywhere}p{margin:0 0 22px;color:#a3afc6}
.pick{display:block;padding:34px 20px;text-align:center;border-radius:20px;background:#1478ff;cursor:pointer;position:relative}.pick b{display:block;font-size:21px}.pick span{color:#dbe9ff;font-size:15px}.pick input{position:absolute;inset:0;width:100%;height:100%;opacity:0;cursor:pointer}.pick:focus-within,.pick.over{outline:3px solid #9cc9ff;outline-offset:3px}
form{display:flex;gap:12px}input#c{flex:1;min-width:0;height:64px;border-radius:16px;border:1px solid #2a3750;background:#0e131f;color:#fff;font:600 30px/1 system-ui;letter-spacing:12px;text-align:center}input#c:focus{outline:2px solid #3b9bff}button{min-height:52px;padding:0 24px;border:1px solid #2a3750;border-radius:16px;background:#0e131f;color:#f2f5fb;font:600 17px system-ui;cursor:pointer}button.go{background:#1478ff;border-color:#1478ff}button:focus-visible{outline:3px solid #9cc9ff;outline-offset:2px}
.bar{height:10px;border-radius:5px;background:#1b2436;overflow:hidden;margin-bottom:12px}.bar i{display:block;height:100%;width:0;background:#3b9bff}#num{color:#f2f5fb;margin-bottom:4px;font-variant-numeric:tabular-nums}.keep{font-size:15px}ul{list-style:none;margin:26px 0 0;padding:0}li{display:flex;gap:16px;justify-content:space-between;padding:13px 2px;border-top:1px solid #1c2536}li b{font-weight:500;overflow-wrap:anywhere}li span{color:#a3afc6;white-space:nowrap}li.ok span{color:#4fd18a}li.bad span{color:#ff8a80}</style>
<main><h1>${esc(device)}</h1>$body</main><script nonce="$nonce">var T=$t;${if (key == null) CODE else "var K=\"$key\";$SEND"}</script></html>"""
    }
    private const val CODE = """var f=document.getElementById('f'),c=document.getElementById('c'),m=document.getElementById('msg');f.onsubmit=function(e){e.preventDefault();fetch('/kod',{method:'POST',body:c.value}).then(function(r){return r.json()}).then(function(o){if(o.key)location.href='/'+o.key;else{m.textContent=T.badcode;c.value='';c.focus()}}).catch(function(){m.textContent=T.failed})};"""
    private const val SEND = """
var $=function(i){return document.getElementById(i)},inp=$('in'),busy=false,xhr=null,sid=null,stop=false,loc=document.documentElement.lang;
function say(t){$('msg').textContent=t}
function size(n){var u=['B','KB','MB','GB','TB'],i=0;while(n>=1000&&i<4){n/=1000;i++}return n.toLocaleString(loc,{maximumFractionDigits:n<10&&i?1:0})+' '+u[i]}
function wait(ms){return new Promise(function(r){setTimeout(r,ms)})}
function end(t){busy=false;sid=null;xhr=null;say(t);$('run').hidden=true;$('pick').hidden=false;$('pb').textContent=T.more;inp.value='';if(lock){lock.release().catch(function(){});lock=null}}
var lock=null;function awake(){if(navigator.wakeLock)navigator.wakeLock.request('screen').then(function(l){lock=l}).catch(function(){})}
function put(f,id,tok,on){return new Promise(function(ok,no){xhr=new XMLHttpRequest();xhr.open('POST','/'+K+'/yukle?sessionId='+encodeURIComponent(sid)+'&fileId='+id+'&token='+encodeURIComponent(tok));xhr.setRequestHeader('Content-Type','application/octet-stream');xhr.upload.onprogress=function(e){on(e.loaded)};xhr.onload=function(){xhr.status==200?ok():no(xhr.responseText.indexOf('session')>=0?'over':xhr.responseText)};xhr.onerror=function(){no('net')};xhr.onabort=function(){no('stop')};xhr.send(f)})}
function alive(){return fetch('/'+K+'/var?sessionId='+encodeURIComponent(sid)).then(function(r){return r.ok},function(){return true})}
function pc(n){return loc=='tr'?'%'+n:n+'%'}
async function send(files){
 if(busy||!files.length)return;busy=true;stop=false;awake();var L=$('list'),rows=[],o={},total=0,done=0,bad=0;L.textContent='';
 files.forEach(function(f,i){o['f'+i]={name:f.name,size:f.size,type:f.type,time:f.lastModified||0};total+=f.size;var li=document.createElement('li'),b=document.createElement('b'),s=document.createElement('span');b.textContent=f.name;s.textContent=size(f.size);li.append(b,s);L.append(li);rows.push([li,s])});
 $('pick').hidden=true;$('run').hidden=false;$('bar').style.width='0';$('num').textContent=(files.length>1?files.length+' '+T.files+', ':'')+size(total);say(T.wait);var a;
 try{var ac=window.AbortController?new AbortController():null;xhr={abort:function(){if(ac)ac.abort()}};var r=await fetch('/'+K+'/sor',{method:'POST',body:JSON.stringify({files:o}),signal:ac?ac.signal:undefined});if(!r.ok)throw 0;a=await r.json()}catch(e){return end(stop?T.stopped:T.failed)}
 if(a.error)return end(a.error=='rejected'?T.refused:a.error=='busy'?T.busy:a.error=='space'?T.space:T.failed);
 if(stop){fetch('/'+K+'/iptal?sessionId='+encodeURIComponent(a.sessionId),{method:'POST'}).catch(function(){});return end(T.stopped)}
 sid=a.sessionId;say(files.length>1?files.length+' '+T.files:files[0].name);var t0=Date.now(),halt=false;
 function show(n){var d=done+n,p=total?d/total:1,s=(Date.now()-t0)/1000,v=s>1.5?d/s:0,x=v?Math.ceil((total-d)/v):0;$('bar').style.width=(p*100)+'%';$('num').textContent=pc(Math.floor(p*100))+' · '+size(d)+' / '+size(total)+(v?' · '+size(v)+'/'+T.sec+(x>0?' · '+(x>=60?Math.round(x/60)+' '+T.min:x+' '+T.sec)+' '+T.left:''):'')}
 for(var i=0;i<files.length&&!stop;i++){var ok=false;for(var k=0;k<3&&!ok&&!stop;k++){try{await put(files[i],'f'+i,a.files['f'+i],show);ok=true}catch(e){if(stop)break;await wait(1200*(k+1));if(e=='over'||!await alive()){stop=true;halt=true;break}show(0)}}
  rows[i][0].className=ok?'ok':'bad';rows[i][1].textContent=ok?'✓':'✕';done+=files[i].size;if(!ok)bad++;show(0)}
 end(halt?T.halt:stop?T.stopped:bad?T.part.replace('#',bad):T.done)
}
inp.onchange=function(){send(Array.prototype.slice.call(inp.files))};
$('stop').onclick=function(){stop=true;if(sid)fetch('/'+K+'/iptal?sessionId='+encodeURIComponent(sid),{method:'POST'}).catch(function(){});if(xhr)xhr.abort()};
window.addEventListener('beforeunload',function(e){if(busy){e.preventDefault();e.returnValue=''}});
window.addEventListener('pagehide',function(){if(sid&&navigator.sendBeacon)navigator.sendBeacon('/'+K+'/iptal?sessionId='+encodeURIComponent(sid))});
var P=$('pick');['dragover','dragenter'].forEach(function(n){document.addEventListener(n,function(e){e.preventDefault();P.className='pick over'})});['dragleave','drop'].forEach(function(n){document.addEventListener(n,function(e){e.preventDefault();P.className='pick'})});
document.addEventListener('drop',function(e){send(Array.prototype.filter.call(e.dataTransfer.files,function(f){return f.size||f.type}))});
"""
}
