package io.github.granuch.tomesmith.reader

import io.github.granuch.tomesmith.book.BookPart
import io.github.granuch.tomesmith.settings.TextFont
import io.github.granuch.tomesmith.settings.TextSettings

/** The look of a page. Colors are CSS values, for example `#1d222b`. */
data class PageStyle(val text: String, val background: String, val accent: String, val settings: TextSettings)

/** Any address works as long as it does not exist: nothing is ever loaded from the network. */
internal const val PAGE_ADDRESS = "https://book.invalid/"

/** Fonts are asked for at this address and come from [FontStore]. */
internal const val FONT_PATH = "/font/"

/** The rules that load the font of the user's choice, and the name to use for it. */
private fun fontCss(settings: TextSettings): Pair<String, String> {
    val font = settings.font
    font.css?.let { return "" to it }
    if (font == TextFont.OWN) {
        // One file has to do for everything; the engine slants and thickens it as needed.
        return "@font-face{font-family:Book;font-display:block;src:url($FONT_PATH${settings.ownFont?.file})}" to "Book,serif"
    }
    // A file that serves two weights contains all of them.
    val normal = if (font.regular == font.bold) "200 900" else "400"
    val faces = buildList {
        add(Triple(font.regular, normal, "normal"))
        add(Triple(font.italic, normal, "italic"))
        if (font.bold != font.regular) {
            add(Triple(font.bold, "700", "normal"))
            add(Triple(font.boldItalic, "700", "italic"))
        }
    }
    return faces.joinToString("") { (file, weight, slant) ->
        "@font-face{font-family:Book;font-display:block;font-weight:$weight;font-style:$slant;src:url($FONT_PATH$file)}"
    } to "Book,serif"
}

/** Turns a part of a book into a page whose columns are the screens. */
internal fun pageHtml(part: BookPart, language: String?, style: PageStyle): String {
    // The language comes from the book and goes into an attribute.
    val lang = language?.takeIf { it.matches(Regex("[A-Za-z]{2,3}([-_][A-Za-z0-9]+)*")) }?.replace('_', '-')
    val text = style.settings
    val (faces, family) = fontCss(text)
    return """<!doctype html><html${lang?.let { " lang=\"$it\"" }.orEmpty()}><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, minimum-scale=1, maximum-scale=1, user-scalable=no">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src $PAGE_ADDRESS; font-src $PAGE_ADDRESS">
<style>
$faces
html{height:100vh;margin:0;overflow-y:hidden}
body{margin:0;box-sizing:border-box;height:100vh;column-width:100vw;column-gap:0;column-fill:auto;
font:${text.size}px/${text.lineHeight / 100f} $family;text-align:${if (text.justify) "justify" else "start"};hyphens:${if (text.hyphens) "auto" else "manual"};overflow-wrap:break-word;color:${style.text};background:${style.background}}
p,h2,h3,.image{padding:0 ${text.margin}px}
p{margin:0;text-indent:1.5em;orphans:2;widows:2}
h2,h3{text-align:left;hyphens:manual;line-height:1.25;break-after:avoid;break-inside:avoid}
h2{font-size:1.35em;margin:0 0 .8em}h2+h2{margin-top:-.5em}h3{font-size:1.1em;margin:1em 0 .5em}
.quote,.verse,.signature{margin-left:1.5em;text-indent:0}.quote{font-style:italic}.verse{text-align:left}.signature{text-align:right;font-style:italic}
.item{text-indent:0;margin-left:1em}.gap{height:1em}.break{break-before:column}
.image{text-align:center;break-inside:avoid;margin:.5em 0}img{max-width:100%;max-height:92vh}
a[data-t]{color:${style.accent}}::highlight(found){background-color:${style.accent}40}::highlight(current){background-color:${style.accent};color:${style.background}}
::highlight(quote){background-color:${style.accent}26}::highlight(noted){background-color:${style.accent}26;text-decoration:underline;text-decoration-color:${style.accent}}
.note,sup,sub{font-size:.75em;line-height:0}.note{vertical-align:super}
</style></head><body>${part.html}</body></html>"""
}

/**
 * Finds pages by characters and the other way round. A picture between paragraphs counts as one. The place of a character is taken from its
 * rectangle, because `caretRangeFromPoint` gave wrong answers in the prototype.
 *
 * `lettersOn` hands over the letters of a page in lines, for `PageLetters`. A space that the end of a line
 * swallowed has no place of its own, but it still counts.
 *
 * `pageWidth` is the width that the engine really gave to a column. It differs a little from the
 * width of the screen and from the rounded `clientWidth`, and scrolling by either of those would
 * shift the text more and more with every page. A column is exactly as wide as a page, and the
 * margins belong to the paragraphs: with margins around the columns the content would end before the
 * edge of the last page, which then could not be scrolled fully into view.
 */
internal const val PAGE_SCRIPT = """
(function(){
var S=document.body.getBoundingClientRect().width,W=function(){return S};
var P=[].slice.call(document.querySelectorAll('[data-o]')).filter(function(e){return e.className=='image'||e.textContent.length>0});
function size(e){return e.textContent.length||1}
function pageAt(n,k){var q=document.createRange();q.setStart(n,k);q.setEnd(n,Math.min(k+1,n.length));var r=q.getClientRects();r=r.length?r[0]:q.getBoundingClientRect();return Math.floor((r.left+scrollX+1)/W())}
function pageIn(p,left){if(p.className=='image')return Math.floor((p.getBoundingClientRect().left+scrollX+1)/W());var t=document.createTreeWalker(p,4),n;while(n=t.nextNode()){if(left<n.length)return pageAt(n,left);left-=n.length}return -1}
window.pageWidth=P.length?S:null;
window.pages=Math.max(1,Math.round(document.documentElement.scrollWidth/S));
function blockAt(o){var l=0,h=P.length-1;while(l<h){var m=(l+h+1)>>1;if(+P[m].dataset.o<=o)l=m;else h=m-1}return l}
window.pageOf=function(o){if(!P.length)return null;var l=blockAt(o);
return Math.max(0,pageIn(P[l],Math.max(0,Math.min(o-P[l].dataset.o,size(P[l])-1))))};
window.firstOn=function(g){if(!P.length)return null;var l=0,h=P.length-1;while(l<h){var m=(l+h)>>1;if(pageIn(P[m],size(P[m])-1)>=g)h=m;else l=m+1}
var a=0,b=size(P[l])-1;while(a<b){var c=(a+b)>>1;if(pageIn(P[l],c)>=g)b=c;else a=c+1}return +P[l].dataset.o+a};
window.linksOn=function(g){var r=[],d=devicePixelRatio;[].forEach.call(document.querySelectorAll('a[data-t]'),function(e){[].forEach.call(e.getClientRects(),function(c){
var x=c.left+scrollX;if(Math.floor((x+1)/S)==g)r.push([e.dataset.t,(x-g*S)*d,c.top*d,(x-g*S+c.width)*d,c.bottom*d])})});return r};
function letter(o){var p=P[blockAt(o)],left=o-p.dataset.o,t=document.createTreeWalker(p,4),n;while(n=t.nextNode()){if(left<n.length)return [n,left];left-=n.length}return null}
function near(o,step,last){var l;while(!(l=letter(o))&&o!=last)o+=step;return l}
function range(a){var s=near(a[0],1,a[1]-1),e=near(a[1]-1,-1,a[0]);if(!s||!e)return null;var r=document.createRange();r.setStart(s[0],s[1]);r.setEnd(e[0],e[1]+1);return r}
window.mark=function(sets){if(!window.Highlight||!CSS.highlights)return false;
Object.keys(sets).forEach(function(name,i){var h=new Highlight();sets[name].map(range).forEach(function(r){if(r)h.add(r)});h.priority=i;CSS.highlights.set(name,h)});return true};
window.lettersOn=function(g){var out=[],d=devicePixelRatio,r=document.createRange();if(!P.length)return out;
var a=firstOn(g),b=g+1<pages?firstOn(g+1):1/0,px=function(v){return Math.round(v*d*10)/10};
for(var i=blockAt(a);i<P.length&&+P[i].dataset.o<b;i++){var o=+P[i].dataset.o,run=null,t=document.createTreeWalker(P[i],4),n;
while(n=t.nextNode()){for(var k=0;k<n.length&&o<b;k++,o++){if(o<a)continue;r.setStart(n,k);r.setEnd(n,k+1);var q=r.getClientRects();q=q[q.length-1];
if(!q){if(run){run[2]+=n.data[k];run[5].push(run[5][run[5].length-1])}continue}
var x=px(q.left+scrollX-g*S),y=px(q.top),z=px(q.bottom);
if(!run||Math.abs(run[3]-y)>1||Math.abs(run[4]-z)>1||x<run[5][run[5].length-1]-2){run=[i,o,'',y,z,[x]];out.push(run)}
run[2]+=n.data[k];run[5].push(px(q.right+scrollX-g*S))}}}return out};
})();
"""
