package io.github.granuch.tomesmith.upload

import android.content.res.Resources
import io.github.granuch.tomesmith.R
import org.json.JSONObject

/** The page in the browser. It holds no secret: the code is only on the phone. */
fun uploadPage(resources: Resources, nonce: String): String {
    val words = JSONObject()
    for ((name, id) in WORDS) words.put(name, resources.getString(id))
    // "<" could end the script too early.
    return PAGE.replace("NONCE", nonce).replace("LANGUAGE", resources.getString(R.string.language)).replace("WORDS", words.toString().replace("<", "\\u003c"))
}

private val WORDS = mapOf(
    "title" to R.string.upload_page_title, "code" to R.string.upload_page_code, "enter" to R.string.upload_page_enter, "wrong" to R.string.upload_page_wrong,
    "drop" to R.string.upload_page_drop, "choose" to R.string.upload_page_choose, "formats" to R.string.upload_page_formats, "waiting" to R.string.upload_page_waiting,
    "gone" to R.string.upload_page_gone, "locked" to R.string.upload_page_locked, "folder" to R.string.upload_page_folder, "ADDED" to R.string.upload_added, "NOT_A_BOOK" to R.string.upload_not_a_book, "PROTECTED" to R.string.error_protected,
    "TOO_LARGE" to R.string.error_too_large, "NO_SPACE" to R.string.upload_no_space, "FAILED" to R.string.upload_failed,
)

// Text gets into the page only through textContent, so a file name can never become a part of it.
private const val PAGE = """<!doctype html><html lang="LANGUAGE"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>Tomesmith</title>
<style nonce="NONCE">
:root{color-scheme:light dark;--ink:#1d222b;--quiet:#5a6373;--line:#ccd2de;--back:#fff;--accent:#1e48b4;--on:#fff}
@media(prefers-color-scheme:dark){:root{--ink:#e4e7ee;--quiet:#a0a8b8;--line:#3b4250;--back:#1b1e26;--accent:#8fb0ff;--on:#14171d}}
*{box-sizing:border-box}[hidden]{display:none!important}
body{margin:0 auto;max-width:640px;padding:40px 20px;background:var(--back);color:var(--ink);font:17px/1.5 system-ui,sans-serif}
h1{font-size:28px;line-height:1.2;margin:0 0 24px}label{display:block;margin-bottom:8px}
input[type=text]{font:inherit;font-size:28px;letter-spacing:.2em;width:7.5em;padding:8px 12px;border:1px solid var(--line);border-radius:4px;background:transparent;color:inherit}
button{font:inherit;font-weight:600;min-height:48px;padding:0 20px;border:0;border-radius:4px;background:var(--accent);color:var(--on);cursor:pointer}
form{display:flex;flex-wrap:wrap;gap:12px;align-items:center}form label{width:100%;margin:0}
#area{border:2px dashed var(--line);border-radius:4px;padding:40px 20px;text-align:center}#area.over{border-color:var(--accent)}#area p{margin:0 0 16px}
.quiet{color:var(--quiet);font-size:15px}#message{min-height:1.5em;margin:12px 0}
ul{list-style:none;margin:24px 0 0;padding:0}li{border-top:1px solid var(--line);padding:12px 0}li div{display:flex;gap:16px;justify-content:space-between}
li span:first-child{overflow-wrap:anywhere}li span:last-child{color:var(--quiet);text-align:right}li.bad span:last-child{color:var(--ink);font-weight:600}
progress{width:100%;height:6px;margin-top:8px;accent-color:var(--accent)}
</style></head><body><h1 id="title"></h1>
<form id="door"><label for="code" id="ask"></label><input type="text" id="code" inputmode="numeric" autocomplete="off" maxlength="9" autofocus><button id="enter"></button></form>
<div id="room" hidden><div id="area"><p id="drop"></p><button id="choose" type="button"></button><input type="file" id="files" multiple hidden></div><p class="quiet" id="formats"></p></div>
<p id="message" role="status"></p><ul id="list"></ul>
<script nonce="NONCE">
(function(){var W=WORDS,E=function(i){return document.getElementById(i)},key=null,queue=[],busy=false;
[['title','title'],['ask','code'],['enter','enter'],['drop','drop'],['choose','choose'],['formats','formats']].forEach(function(p){E(p[0]).textContent=W[p[1]]});
function door(text){key=null;E('door').hidden=false;E('room').hidden=true;E('message').textContent=text;E('code').value='';E('code').focus()}
E('door').addEventListener('submit',function(e){e.preventDefault();var c=E('code').value.replace(/\D/g,'');if(c.length!=6)return door(W.wrong);
fetch('/enter',{method:'POST',headers:{'X-Code':c},body:''}).then(function(r){
if(!r.ok)return door(r.status==403?W.wrong:r.status==429?W.locked:W.gone);return r.text().then(function(k){key=k;E('door').hidden=true;E('room').hidden=false;E('message').textContent='';next()})}).catch(function(){E('message').textContent=W.gone})});
function add(files){[].forEach.call(files,function(f){var li=document.createElement('li'),row=document.createElement('div'),name=document.createElement('span'),state=document.createElement('span');
name.textContent=f.name;state.textContent=W.waiting;row.append(name,state);li.append(row);E('list').prepend(li);queue.push({file:f,li:li,state:state})});next()}
function called(f){try{return encodeURIComponent(f.name)}catch(e){return 'book'}}
function next(){if(busy||!key||!queue.length)return;busy=true;var q=queue.shift(),x=new XMLHttpRequest(),p=document.createElement('progress');p.max=1;p.value=0;q.li.append(p);
function done(word,bad){busy=false;p.remove();q.state.textContent=W[word]||W.FAILED;q.li.classList.toggle('bad',bad);if(!bad)E('message').textContent='';next()}
x.open('PUT','/book');x.setRequestHeader('X-Key',key);x.setRequestHeader('X-Name',called(q.file));
x.upload.onprogress=function(e){if(e.lengthComputable){p.value=e.loaded/e.total;q.state.textContent=Math.floor(100*e.loaded/e.total)+'%'}};
x.onload=function(){if(x.status==401){queue.unshift(q);busy=false;p.remove();q.state.textContent=W.waiting;return door(W.wrong)}done(x.status==200?'ADDED':x.responseText,x.status!=200)};
x.onerror=function(){done('FAILED',true);E('message').textContent=W.gone};x.send(q.file)}
E('choose').addEventListener('click',function(){E('files').click()});E('files').addEventListener('change',function(){add(this.files);this.value=''});
['dragover','drop'].forEach(function(n){document.addEventListener(n,function(e){e.preventDefault()})});
var A=E('area');A.addEventListener('dragover',function(){A.classList.add('over')});A.addEventListener('dragleave',function(){A.classList.remove('over')});
A.addEventListener('drop',function(e){A.classList.remove('over');var files=[],folder=false;[].forEach.call(e.dataTransfer.items,function(i){
var n=i.webkitGetAsEntry&&i.webkitGetAsEntry();if(n&&n.isDirectory)folder=true;else if(i.kind=='file')files.push(i.getAsFile())});add(files);if(folder)E('message').textContent=W.folder});
window.addEventListener('beforeunload',function(e){if(busy||queue.length)e.preventDefault()});
})();
</script></body></html>"""
