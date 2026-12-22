package com.bookreader.app.reader

import com.bookreader.app.book.BookPart

/** Colors as CSS values, for example `#1d222b`. */
data class PageStyle(val text: String, val background: String, val muted: String, val accent: String)

/** Any address works as long as it does not exist: nothing is ever loaded from the network. */
internal const val PAGE_ADDRESS = "https://book.invalid/"

internal const val SIDE_MARGIN = 24

/** Turns a part of a book into a page whose columns are the screens. */
internal fun pageHtml(part: BookPart, language: String?, style: PageStyle): String {
    // The language comes from the book and goes into an attribute.
    val lang = language?.takeIf { it.matches(Regex("[A-Za-z]{2,3}([-_][A-Za-z0-9]+)*")) }?.replace('_', '-')
    return """<!doctype html><html${lang?.let { " lang=\"$it\"" }.orEmpty()}><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, minimum-scale=1, maximum-scale=1, user-scalable=no">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src $PAGE_ADDRESS">
<style>
html{height:100vh;margin:0;overflow-y:hidden}
body{margin:0;box-sizing:border-box;height:100vh;padding:0 ${SIDE_MARGIN}px;column-width:calc(100vw - ${2 * SIDE_MARGIN}px);column-gap:${2 * SIDE_MARGIN}px;column-fill:auto;
font:19px/1.5 serif;text-align:justify;hyphens:auto;overflow-wrap:break-word;color:${style.text};background:${style.background}}
p{margin:0;text-indent:1.5em;orphans:2;widows:2}
h2,h3{text-align:left;hyphens:manual;line-height:1.25;break-after:avoid;break-inside:avoid}
h2{font-size:1.35em;margin:0 0 .8em}h2+h2{margin-top:-.5em}h3{font-size:1.1em;margin:1em 0 .5em}
.quote,.verse,.signature{margin-left:1.5em;text-indent:0}.quote{font-style:italic}.verse{text-align:left}.signature{text-align:right;font-style:italic}
.item{text-indent:0;margin-left:1em}.gap{height:1em}
.image{text-align:center;break-inside:avoid;margin:.5em 0}img{max-width:100%;max-height:92vh}
.note{color:${style.accent};font-size:.75em;vertical-align:super;line-height:0}
</style></head><body>${part.html}</body></html>"""
}

/**
 * Finds pages by characters and the other way round. The place of a character is taken from its
 * rectangle, because `caretRangeFromPoint` gave wrong answers in the prototype.
 *
 * `layoutPages` returns the width of one page. It is a whole number that the engine chose, usually
 * a little more than the width of the screen, so scrolling by the width of the screen would shift
 * the text more and more with every page. The width of the content ends with the last column,
 * without the margin after it, so an invisible point beyond the far edge is added; otherwise the
 * last page cannot be scrolled fully into view.
 */
internal const val PAGE_SCRIPT = """
(function(){
var S=0,W=function(){return S};
var P=[].slice.call(document.querySelectorAll('[data-o]')).filter(function(e){return e.textContent.length>0});
function pageAt(n,k){var q=document.createRange();q.setStart(n,k);q.setEnd(n,Math.min(k+1,n.length));var r=q.getClientRects();r=r.length?r[0]:q.getBoundingClientRect();return Math.floor((r.left+scrollX+1)/W())}
function pageIn(p,left){var t=document.createTreeWalker(p,4),n;while(n=t.nextNode()){if(left<n.length)return pageAt(n,left);left-=n.length}return -1}
window.pages=0;
window.layoutPages=function(){if(!P.length)return null;S=document.documentElement.clientWidth;var b=document.body;b.style.width=S+'px';b.style.columnWidth=(S-${2 * SIDE_MARGIN})+'px';
pages=Math.max(1,Math.ceil((document.documentElement.scrollWidth-30)/S));
var s=document.createElement('div');s.style.cssText='position:absolute;top:0;height:1px;width:8px;left:'+(pages*S)+'px';document.documentElement.appendChild(s);return S};
window.pageOf=function(o){if(!P.length)return null;var l=0,h=P.length-1;while(l<h){var m=(l+h+1)>>1;if(+P[m].dataset.o<=o)l=m;else h=m-1}
return Math.max(0,pageIn(P[l],Math.max(0,Math.min(o-P[l].dataset.o,P[l].textContent.length-1))))};
window.firstOn=function(g){if(!P.length)return null;var l=0,h=P.length-1;while(l<h){var m=(l+h)>>1;if(pageIn(P[m],P[m].textContent.length-1)>=g)h=m;else l=m+1}
var a=0,b=P[l].textContent.length-1;while(a<b){var c=(a+b)>>1;if(pageIn(P[l],c)>=g)b=c;else a=c+1}return +P[l].dataset.o+a};
})();
"""
