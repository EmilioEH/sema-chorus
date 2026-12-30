package com.emilioeh.semachorus.work

import kotlinx.serialization.Serializable
import java.io.File

/** What happened when a page was really opened and its buttons were pressed. */
@Serializable
data class PageReport(
    val errors: List<String> = emptyList(),
    /** How much there is to see: letters on the page, plus pictures and drawings. */
    val shows: Int = 0,
    /** How many pixels it sticks out on a narrow screen. */
    val wide: Int = 0,
    val buttons: Int = 0,
    val pressed: Int = 0,
    val froze: Boolean = false,
    /** The words on its buttons. */
    val names: List<String> = emptyList(),
    /** Buttons that did nothing you could see. */
    val quiet: List<String> = emptyList(),
    /** Slips that ended up on the page, like NaN. */
    val odd: List<String> = emptyList(),
    /** Parts that the app wrote something into and that never showed. */
    val unseen: List<String> = emptyList(),
) {
    /** What is certainly wrong. Whether it looks good or does what you meant can't be seen from here. */
    val broken: List<String> get() = buildList {
        if (froze) add("The page freezes and stops answering.")
        else if (errors.isEmpty() && shows == 0) add("The page is empty.")
        addAll(errors.distinct().take(4))
        odd.forEach { add("The page shows “$it” where a real value should be.") }
        unseen.forEach { add("The app writes into “$it”, but that part never shows on the page.") }
        if (wide > 8) add("The page is $wide px too wide for a $NARROW px screen, so it scrolls sideways.")
    }

    companion object { const val NARROW = 380 }
}

/** Opens a web app the way you would, and looks for things that break. */
fun interface PageCheck { suspend fun check(root: File): PageReport }

/** What the preview on the phone and every check share, also the check on a computer. */
object Page {
    const val RULES = "default-src 'self' 'unsafe-inline' 'unsafe-eval' data: blob:; connect-src 'self'; form-action 'self'"

    /** Every project gets an address of its own, so one app can't read what another one saved. */
    fun host(projectId: String) = "${projectId.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "app" }}.sema.local"

    /**
     * Looks at the open page, types something in every box and presses the buttons one by one. It leaves the answer in
     * window.__sema, because a page can't be waited for from outside.
     */
    const val PROBE = """(function(){
  var seen=function(e){var r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>1&&r.height>1&&s.visibility!='hidden'};
  var all=function(q){return Array.prototype.slice.call(document.querySelectorAll(q))};
  var out={shows:(document.body?document.body.innerText.trim().length:0)+all('canvas,img,svg').filter(seen).length,wide:Math.max(0,document.documentElement.scrollWidth-document.documentElement.clientWidth),buttons:0,pressed:0,names:[],quiet:[],odd:[],unseen:[],done:false};
  window.__sema=out;
  var fill=function(){all('input,textarea').filter(seen).forEach(function(e){
    if(e.value||/^(checkbox|radio|button|submit|range|color|file|hidden)$/.test(e.type))return;
    e.value={number:'12',date:'2026-06-15',time:'08:30',month:'2026-06',email:'a@b.co',tel:'5550100'}[e.type]||'Test';
    ['input','change'].forEach(function(n){e.dispatchEvent(new Event(n,{bubbles:true}))})})};
  var talked=0;['alert','confirm','prompt'].forEach(function(n){var was=window[n];window[n]=function(){talked++;return was.apply(window,arguments)}});
  var label=function(e){return (e.innerText||e.value||e.getAttribute('aria-label')||e.title||'').trim().replace(/\s+/g,' ').slice(0,40)};
  // Only what can be seen counts: a result written into a hidden box is the very thing to catch.
  var look=function(){var s='';try{s=JSON.stringify(localStorage)}catch(x){}
    return [talked,document.body.innerText,all('button').filter(seen).map(function(e){return e.disabled}).join('~'),all('input,textarea,select').map(function(e){return e.type=='checkbox'||e.type=='radio'?e.checked:e.value}).join('~'),all('body,body *').filter(seen).map(function(e){return e.tagName+(e.getAttribute('class')||'')+(e.getAttribute('style')||'')}).join('~'),s].join('|')};
  var slips=function(){(document.body.innerText.match(/\b(NaN|undefined|Infinity)\b|\[object Object\]/g)||[]).forEach(function(w){if(out.odd.indexOf(w)<0)out.odd.push(w)})};
  // Some buttons may do nothing: there is nothing to clear, or it only makes a sound or draws.
  var mayRest=/^(reset|clear|cancel|close|delete|remove|undo|stop|pause|back|ok|play|sound)\b/i;
  // What the app writes and where: a part that changes and was never once to be seen is a result you miss.
  var wrote={},shown={},track=function(){all('[id]').forEach(function(e){if(/^(SCRIPT|STYLE|TEMPLATE|OPTION|SELECT)$/.test(e.tagName)||e.children.length>12)return;
    var t=(e.textContent||'').trim();if(seen(e)){shown[e.id]=1;return}
    if(!wrote[e.id])wrote[e.id]=[t];else if(wrote[e.id].indexOf(t)<0&&t)wrote[e.id].push(t)})};
  var last=null,was='',restful=function(){return !label(last)||mayRest.test(label(last))||all('canvas,audio,video').length>0};
  var after=function(){if(last){if(look()==was&&!restful()&&out.quiet.indexOf(label(last))<0)out.quiet.push(label(last));last=null}slips();track()};
  var used=[],next=function(late){
    // A countdown shows its first tick after a second.
    if(last&&!late&&look()==was&&!restful()){setTimeout(function(){next(true)},1200);return}
    after();
    var todo=all('button,[role=button],input[type=submit],input[type=button]').filter(function(e){return seen(e)&&!e.disabled&&used.indexOf(e)<0});
    if(!out.pressed)out.buttons=todo.length;
    if(!todo.length||out.pressed>=14){for(var k in wrote)if(!shown[k]&&wrote[k].length>1&&out.unseen.indexOf(k)<0)out.unseen.push(k);out.done=true;return}
    var b=todo[0];used.push(b);out.pressed++;fill();if(label(b)&&out.names.indexOf(label(b))<0)out.names.push(label(b));last=b;was=look();
    try{b.click()}finally{setTimeout(function(){next()},120)}};
  track();setTimeout(function(){next()},60)})()"""
}
