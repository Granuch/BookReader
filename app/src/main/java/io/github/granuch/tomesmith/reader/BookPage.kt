package io.github.granuch.tomesmith.reader

import io.github.granuch.tomesmith.book.BookContent
import io.github.granuch.tomesmith.book.BookPart
import io.github.granuch.tomesmith.data.QuoteColor
import io.github.granuch.tomesmith.settings.TextFont
import io.github.granuch.tomesmith.settings.TextSettings
import io.github.granuch.tomesmith.ui.quoteInk

/** The look of a page. Colors are CSS values of the form `#1d222b`; [dark] says which kind the background is. */
data class PageStyle(val text: String, val background: String, val accent: String, val settings: TextSettings, val dark: Boolean = false) {
    /** Whether a page looks the same in both. The ways of turning it and the settings of a PDF are not a part of it. */
    fun looksLike(other: PageStyle) = this == other.copy(settings = other.settings.copy(animation = settings.animation, volumeKeys = settings.volumeKeys, cropMargins = settings.cropMargins, scrollPages = settings.scrollPages, warmth = settings.warmth, rotation = settings.rotation))
}

/** Any address works as long as it does not exist: nothing is ever loaded from the network. */
internal const val PAGE_ADDRESS = "https://book.invalid/"

/** Fonts are asked for at this address and come from [FontStore]. */
internal const val FONT_PATH = "/font/"

/** One step of [TextSettings.thickness] in font sizes. A line around the letters works with every font and moves no letter. */
private const val THICKER = 0.008f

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

private fun markName(color: QuoteColor, noted: Boolean) = color.name.lowercase() + if (noted) "Noted" else ""

/** The marks of the quotes on a web page: every color without and with the line below that stands for a note. */
internal val quoteMarkNames = QuoteColor.entries.flatMap { listOf(markName(it, noted = false), markName(it, noted = true)) }

internal val QuoteMark.name: String get() = markName(color, noted)

private fun quoteCss(style: PageStyle): String = QuoteColor.entries.joinToString("") { color ->
    val ink = quoteInk(color, style.accent.removePrefix("#").toInt(16) or OPAQUE, style.dark)
    val fill = "background-color:${css(ink.fill)}"
    "::highlight(${markName(color, noted = false)}){$fill}::highlight(${markName(color, noted = true)}){$fill;text-decoration:underline;text-decoration-color:${css(ink.line)}}"
}

private const val OPAQUE = 0xFF shl 24

/** Android puts the transparency first, a web page puts it last. */
private fun css(argb: Int) = "#%06x%02x".format(argb and 0xFFFFFF, argb ushr 24)

/** Turns a part of a book into a page: its columns are the screens, or it is one long strip to scroll. */
internal fun pageHtml(part: BookPart, language: String?, style: PageStyle): String {
    // The language comes from the book and goes into an attribute.
    val lang = language?.takeIf { it.matches(Regex("[A-Za-z]{2,3}([-_][A-Za-z0-9]+)*")) }?.replace('_', '-')
    val text = style.settings
    val (faces, family) = fontCss(text)
    val layout = if (text.scroll) {
        // The empty space above a heading belongs to the text, or its height would be wrong.
        "body{margin:0;display:flow-root;padding:1em 0 3em;"
    } else {
        "html{height:100vh;margin:0;overflow-y:hidden}body{margin:0;box-sizing:border-box;height:100vh;column-width:100vw;column-gap:0;column-fill:auto;"
    }
    return """<!doctype html><html${lang?.let { " lang=\"$it\"" }.orEmpty()}><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, minimum-scale=1, maximum-scale=1, user-scalable=no">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src $PAGE_ADDRESS; font-src $PAGE_ADDRESS">
<style>
$faces
$layout
font:${text.size}px/${text.lineHeight / 100f} $family;text-align:${if (text.justify) "justify" else "start"};hyphens:${if (text.hyphens) "auto" else "manual"};letter-spacing:${text.letterSpacing / 100f}em;-webkit-text-stroke:${text.thickness * THICKER}em;overflow-wrap:break-word;color:${style.text};background:${style.background}}
p,h2,h3,.image{padding:0 ${text.margin}px}
p{margin:0 0 ${text.paragraphGap / 100f}em;text-indent:${text.indent / 100f}em;orphans:2;widows:2}
h2,h3{text-align:left;hyphens:manual;line-height:1.25;break-after:avoid;break-inside:avoid}
h2{font-size:1.35em;margin:0 0 .8em}p+h2,.image+h2{margin-top:1.2em}h2+h2{margin-top:-.5em}h3{font-size:1.1em;margin:1em 0 .5em}
.quote,.verse,.signature{margin-left:1.5em;text-indent:0}.quote{font-style:italic}.verse{text-align:left;margin-bottom:0}.signature{text-align:right;font-style:italic}
.item{text-indent:0;margin-left:1em}.gap{height:1em}.break{${if (text.scroll) "height:4em" else "break-before:column"}}
.image{text-align:center;break-inside:avoid;margin:.5em 0}img{max-width:100%;max-height:92vh}
a[data-t]{color:${style.accent}}::highlight(found){background-color:${style.accent}40}::highlight(current){background-color:${style.accent};color:${style.background}}
${quoteCss(style)}
.note,sup,sub{font-size:.75em;line-height:0}.note{vertical-align:super}
</style></head><body>${part.html}</body></html>"""
}

/**
 * A name for everything that decides where the pages end: the text, its look without the colors, and [screen], which
 * is what the phone adds. Two times the same name means that every part has the same size again.
 */
internal fun lookOf(content: BookContent, style: PageStyle, screen: String): String {
    val rules = pageHtml(BookPart("", 0, 0), content.language, style.copy(text = "", background = "", accent = "#000000", dark = false))
    val text = content.parts.fold(0) { hash, part -> 31 * hash + part.html.hashCode() }
    return "%s-%08x-%08x".format(screen, rules.hashCode(), text)
}

/**
 * What both ways of showing a book need: the blocks with text (`P`), single letters, marks, and `letters`, which
 * hands over the place of every letter from `a` up to `b` in lines, for `PageLetters`. A space that the end of a
 * line swallowed has no place of its own, but it still counts.
 *
 * For a letter at the end or the beginning of a line the engine names several places. A swallowed space gets an
 * empty one at the end of its line and another one where the next line begins, which may be on the next page. The
 * first letter after a divided word gets the hyphen in the line above as well. `place` chooses the real one, and
 * everything has to ask it: when the pages and the letters did not agree, the last letter of a page lay at the top
 * of the next one, and a finger anywhere above the last line seemed to be behind the end of the page.
 */
private const val TEXT_SCRIPT = """
var P=[].slice.call(document.querySelectorAll('[data-o]')).filter(function(e){return e.className=='image'||e.textContent.length>0});
function size(e){return e.textContent.length||1}
function blockAt(o){var l=0,h=P.length-1;while(l<h){var m=(l+h+1)>>1;if(+P[m].dataset.o<=o)l=m;else h=m-1}return l}
function letterIn(p,left){var t=document.createTreeWalker(p,4),n;while(n=t.nextNode()){if(left<n.length)return [n,left];left-=n.length}return null}
function letter(o){var p=P[blockAt(o)];return letterIn(p,o-p.dataset.o)}
function place(q){for(var i=q.length-1;i>0;i--)if(q[i].width>0)return q[i];return q[0]}
function near(o,step,last){var l;while(!(l=letter(o))&&o!=last)o+=step;return l}
function range(a){var s=near(a[0],1,a[1]-1),e=near(a[1]-1,-1,a[0]);if(!s||!e)return null;var r=document.createRange();r.setStart(s[0],s[1]);r.setEnd(e[0],e[1]+1);return r}
window.mark=function(sets){if(!window.Highlight||!CSS.highlights)return false;
Object.keys(sets).forEach(function(name,i){var h=new Highlight();sets[name].map(range).forEach(function(r){if(r)h.add(r)});h.priority=i;CSS.highlights.set(name,h)});return true};
function target(e){return e.tagName=='IMG'?e.getAttribute('src'):e.dataset.t}
function letters(a,b,X,Y){var out=[],d=devicePixelRatio,r=document.createRange(),px=function(v){return Math.round(v*d*10)/10};
for(var i=blockAt(a);i<P.length&&+P[i].dataset.o<b;i++){var o=+P[i].dataset.o,run=null,t=document.createTreeWalker(P[i],4),n;
while(n=t.nextNode()){for(var k=0;k<n.length&&o<b;k++,o++){if(o<a)continue;r.setStart(n,k);r.setEnd(n,k+1);var q=place(r.getClientRects());
if(!q){if(run){run[2]+=n.data[k];run[5].push(run[5][run[5].length-1])}continue}
var x=px(q.left+scrollX-X),y=px(q.top+scrollY-Y),z=px(q.bottom+scrollY-Y);
if(!run||Math.abs(run[3]-y)>1||Math.abs(run[4]-z)>1||x<run[5][run[5].length-1]-2){run=[i,o,'',y,z,[x]];out.push(run)}
run[2]+=n.data[k];run[5].push(px(q.right+scrollX-X))}}}return out}
"""

/**
 * Finds pages by characters and the other way round. A picture between paragraphs counts as one. The place of a character is taken from its
 * rectangle, because `caretRangeFromPoint` gave wrong answers in the prototype.
 *
 * `pageWidth` is the width that the engine really gave to a column. It differs a little from the
 * width of the screen and from the rounded `clientWidth`, and scrolling by either of those would
 * shift the text more and more with every page. A column is exactly as wide as a page, and the
 * margins belong to the paragraphs: with margins around the columns the content would end before the
 * edge of the last page, which then could not be scrolled fully into view.
 */
internal const val PAGE_SCRIPT = """
(function(){$TEXT_SCRIPT
var S=document.body.getBoundingClientRect().width,W=function(){return S};
function pageAt(n,k){var q=document.createRange();q.setStart(n,k);q.setEnd(n,Math.min(k+1,n.length));var r=place(q.getClientRects())||q.getBoundingClientRect();return Math.floor((r.left+scrollX+1)/W())}
function pageIn(p,left){if(p.className=='image')return Math.floor((p.getBoundingClientRect().left+scrollX+1)/W());var l=letterIn(p,left);return l?pageAt(l[0],l[1]):-1}
window.pageWidth=P.length?S:null;
window.pages=Math.max(1,Math.round(document.documentElement.scrollWidth/S));
window.pageOf=function(o){if(!P.length)return null;var l=blockAt(o);
return Math.max(0,pageIn(P[l],Math.max(0,Math.min(o-P[l].dataset.o,size(P[l])-1))))};
window.firstOn=function(g){if(!P.length)return null;var l=0,h=P.length-1;while(l<h){var m=(l+h)>>1;if(pageIn(P[m],size(P[m])-1)>=g)h=m;else l=m+1}
var a=0,b=size(P[l])-1;while(a<b){var c=(a+b)>>1;if(pageIn(P[l],c)>=g)b=c;else a=c+1}return +P[l].dataset.o+a};
window.linksOn=function(g){var r=[],d=devicePixelRatio;[].forEach.call(document.querySelectorAll('a[data-t],img'),function(e){[].forEach.call(e.getClientRects(),function(c){
var x=c.left+scrollX;if(Math.floor((x+1)/S)==g)r.push([target(e),(x-g*S)*d,c.top*d,(x-g*S+c.width)*d,c.bottom*d,e.tagName])})});return r};
window.lettersOn=function(g){return P.length?letters(firstOn(g),g+1<pages?firstOn(g+1):1/0,g*S,0):[]};
})();
"""

/**
 * The same for a part that is scrolled. Heights are counted from the beginning of the part, in CSS pixels.
 * `shown` answers with the first letter whose line begins on the screen, the first one whose line does not end
 * there any more, and the one in the `middle`, or -1 when that is not in this part.
 */
internal const val SCROLL_SCRIPT = """
(function(){$TEXT_SCRIPT
var end=P.length?+P[P.length-1].dataset.o+size(P[P.length-1]):0;
window.partHeight=P.length?document.body.getBoundingClientRect().height:null;
function box(p,k){var r=null;if(p.className!='image'){var q=document.createRange(),c=size(p);for(var i=0;i<c&&!r;i++){[k-i,k+i].forEach(function(j){
if(r||j<0||j>=c)return;var l=letterIn(p,j);q.setStart(l[0],l[1]);q.setEnd(l[0],l[1]+1);r=place(q.getClientRects())})}}
r=r||p.getBoundingClientRect();return [r.top+scrollY,r.bottom+scrollY]}
function first(test){var l=0,h=P.length;while(l<h){var m=(l+h)>>1;if(test(box(P[m],size(P[m])-1)))h=m;else l=m+1}if(l==P.length)return end;
var a=0,b=size(P[l])-1;while(a<b){var c=(a+b)>>1;if(test(box(P[l],c)))b=c;else a=c+1}return +P[l].dataset.o+a}
window.placeOf=function(o){if(!P.length)return null;var l=blockAt(o),k=Math.max(0,Math.min(o-P[l].dataset.o,size(P[l])-1));return l+k?Math.max(0,box(P[l],k)[0]):0};
window.shown=function(from,to,middle){if(!P.length)return null;return first(function(b){return b[0]>=from-2})+','+first(function(b){return b[1]>to+2})+','+
(middle>=0&&middle<=partHeight?first(function(b){return b[1]>=middle}):-1)};
window.linksBetween=function(from,to){var r=[],d=devicePixelRatio;[].forEach.call(document.querySelectorAll('a[data-t],img'),function(e){[].forEach.call(e.getClientRects(),function(c){
var y=c.top+scrollY,z=c.bottom+scrollY;if(z>from&&y<to)r.push([target(e),c.left*d,y*d,c.right*d,z*d,e.tagName])})});return r};
window.lettersBetween=function(from,to){return P.length?letters(first(function(b){return b[1]>from+2}),first(function(b){return b[0]>=to-2}),0,0):[]};
})();
"""
