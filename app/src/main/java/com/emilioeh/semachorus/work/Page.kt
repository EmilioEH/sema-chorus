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
) {
    /** What is certainly wrong. Whether it looks good or does what you meant can't be seen from here. */
    val broken: List<String> get() = buildList {
        if (froze) add("The page freezes and stops answering.")
        else if (errors.isEmpty() && shows == 0) add("The page is empty.")
        addAll(errors.distinct().take(4))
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
  var out={shows:(document.body?document.body.innerText.trim().length:0)+all('canvas,img,svg').filter(seen).length,wide:Math.max(0,document.documentElement.scrollWidth-document.documentElement.clientWidth),buttons:0,pressed:0,done:false};
  window.__sema=out;
  var fill=function(){all('input,textarea').filter(seen).forEach(function(e){
    if(e.value||/^(checkbox|radio|button|submit|range|color|file|hidden)$/.test(e.type))return;
    e.value={number:'12',date:'2026-06-15',time:'08:30',month:'2026-06',email:'a@b.co',tel:'5550100'}[e.type]||'Test';
    ['input','change'].forEach(function(n){e.dispatchEvent(new Event(n,{bubbles:true}))})})};
  var used=[],next=function(){
    var todo=all('button,[role=button],input[type=submit],input[type=button]').filter(function(e){return seen(e)&&!e.disabled&&used.indexOf(e)<0});
    if(!out.pressed)out.buttons=todo.length;
    if(!todo.length||out.pressed>=14){out.done=true;return}
    used.push(todo[0]);out.pressed++;fill();
    try{todo[0].click()}finally{setTimeout(next,90)}};
  setTimeout(next,60)})()"""
}
