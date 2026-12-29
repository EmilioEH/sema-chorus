package com.emilioeh.semachorus.ai

import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.talk.*

/**
 * Sema's own voice: Gemma 4 E2B on the phone. It answers you, asks the questions before a plan and names new projects.
 * Until the model is downloaded, and for planning, building and checking, [sample] still makes things up.
 *
 * A message takes a few short turns. First the model says what the message means, by picking from a list that the app
 * wrote. Then, only if you were asking or talking, it writes the answer, with the few rules that fit that kind of talk.
 * Your request itself is never reworded: the planner gets your exact words.
 */
class GemmaBrain(private val talker: Talker, private val sample: Brain, private val ready: () -> Boolean, private val now: () -> Long = System::currentTimeMillis, private val note: (String) -> Unit = {}) : Brain by sample {
    // Only when that is all you say. "Wait, what does step 2 do?" is a question.
    private val pause = Regex("^(please )?(pause|stop|hold on|wait)( please| now| it| that| the work| working)*[.! ]*$", RegexOption.IGNORE_CASE)
    private val goOn = Regex("^(please )?(resume|continue|go on|carry on|keep going)( please| now| the work| working)*[.! ]*$", RegexOption.IGNORE_CASE)

    override suspend fun reply(said: Msg, world: World): Reply {
        if (Moods.inDanger(said.text)) return Reply(Moods.HELP, does = Does.Listen)
        if (!ready()) return sample.reply(said, world)
        val question = Prompts.openQuestion(said, world)
        // These need no AI, so they are right every time.
        Fixed.firstWords(said, world)?.let { return it }
        if (question?.await == Await.CLARIFY && Fixed.justBuild(said.text)) return Reply("", does = Does.JustBuild)
        if (question != null && said.text in question.chips) return Reply("", does = Does.TakeAsAnswer)
        if (question?.await == Await.CLARIFY && Interview.unsure(said.text)) return Reply("", does = Does.TakeAsAnswer)
        if (pause.matches(said.text)) return Fixed.paused
        if (goOn.matches(said.text)) return Fixed.goingOn
        if (question == null && Prompts.isOverview(said.text)) return Reply(world.report(said.projectId))
        return try {
            val calm = question == null && world.item(said.aboutItem)?.open != true
            if (question == null && Prompts.isScolded(said.text)) return talk(said, world, null)
            if (Prompts.wantsToInstall(said.text)) return Reply(Prompts.NOT_REAL)
            if (calm && Prompts.isDisputed(said.text)) return aboutWork(said, world)
            if (question?.await == Await.CLARIFY && !Prompts.isQuestion(said.text) && world.projects.none { it.id != question.projectId && said.text.contains(it.name, ignoreCase = true) }) {
                val likely = talker.choose(Interview.heard(question.asks ?: question.text, said, world.job(question.awaitJob)), "ABC")
                note("[answer %.2f aside %.2f asks %.2f]".format(likely[0], likely[1], likely[2]))
                return when (Interview.heard(likely)) {
                    Interview.Heard.ANSWER -> Reply("", does = Does.TakeAsAnswer)
                    Interview.Heard.ASIDE -> talk(said, world, question)
                    Interview.Heard.ASKS_BACK -> aboutWork(said, world)
                }
            }
            val meanings = Prompts.meanings(said, world)
            val means = Prompts.decide(said, world, meanings, talker.choose(Prompts.pick(said, world, meanings, now()), Prompts.letters(meanings.size)))
            when (val does = means.does) {
                null, Does.Nothing -> when {
                    means.reply != null -> Reply(means.reply)
                    means.chat || calm && Moods.isOpinion(said.text) -> talk(said, world, question)
                    else -> aboutWork(said, world)
                }
                Does.AskWhere -> Fixed.askWhere(world)
                is Does.Pause -> if (does.on) Fixed.paused else Fixed.goingOn
                else -> Reply("", does = does)
            }
        } catch (e: TalkFailed) { Reply(e.message!!) }
    }

    private suspend fun aboutWork(said: Msg, world: World) = Reply(written(said, Prompts.answer(said, world, now()), null) ?: "I don't have an answer to that.")

    // "Are you ChatGPT?" and "did you push it?" are about Sema and this app. The answers are in the saved facts and rules.
    private val aboutSema = Regex("\\b(you|your|yours|u|ur|sema)\\b", RegexOption.IGNORE_CASE)

    private suspend fun talk(said: Msg, world: World, question: Msg?): Reply {
        val mood = Moods.decide(said, talker.choose(Moods.pick(said, world), Moods.letters()))
        if (mood == Mood.CANT) return Reply(Prompts.CANT)
        if (mood == Mood.KNOW && aboutSema.containsMatchIn(said.text)) return aboutWork(said, world)
        val before = if (mood == Mood.PLAY) world.chat.filter { !it.mine }.takeLast(6).map { it.text } else emptyList()
        var text = written(said, Moods.answer(said, world, mood), mood, before) ?: Moods.instead(mood)
        var sure = 1f
        if (mood == Mood.KNOW && !Moods.admits(text)) {
            sure = talker.choose(Moods.sure(said, text), "AB")[0]
            if (sure < Moods.SURE) { note("[thrown out: $text]"); text = Moods.DONT_KNOW }
        }
        note("[$mood${if (sure < 1f) " %.2f".format(sure) else ""}]")
        if (mood == Mood.LOW) return Reply(text, does = Does.Listen)
        return Reply(text + (pickUp(said, world, question, mood)?.let { "\n\n$it" } ?: ""))
    }

    /** Up to three tries. [mood] is null for words about the work. */
    private suspend fun written(said: Msg, prompt: String, mood: Mood?, before: List<String> = emptyList()): String? {
        val taken = before + if (mood == Mood.PLAY || mood == Mood.IDEA || mood == Mood.LOW) Moods.lines else emptyList()
        repeat(3) { n ->
            val text = Manners.tidy(Prompts.clean(talker.say(prompt, heat = mood?.heat ?: .2f, seed = said.id + n * 31)), mood)
            if (text.isNotBlank() && Manners.fits(text, mood) && !Manners.copied(text, taken)) return text
            note("[again: $text]")
        }
        return null
    }

    private val hello = Regex("^(hi|hey|hello|yo|morning|good (morning|afternoon|evening)|sup|hiya|what's up)( there| again| sema)*[.! ]*$", RegexOption.IGNORE_CASE)

    /** You wandered off in the middle of something. Sema plays along, and the app remembers where you were. Once, not every time. */
    private fun pickUp(said: Msg, world: World, question: Msg?, mood: Mood): String? {
        if (mood == Mood.WRONG) return null
        if (question != null) {
            if (question.asks != null) return null
            val name = world.project(question.projectId)?.takeIf { !it.unnamed }?.name
            return "Back to ${name ?: "your app"}: ${Regex("(?<=[.!?])\\s+").split(question.text).last()}"
        }
        if (said.aboutItem != null || mood != Mood.PLAY) return null
        val last = world.chat.lastOrNull { it.id < said.id && !it.mine }
        val item = when {
            last?.projectId != null -> world.waitingItems(last.projectId).firstOrNull()
            hello.matches(said.text.trim().replace('’', '\'')) -> world.waitingItems(said.projectId).firstOrNull()
            else -> null
        } ?: return null
        val job = world.job(item.jobId)?.title ?: return null
        return when (item.kind) {
            Kind.BUILD -> "“$job” is still waiting for you to try it."
            Kind.PLAN -> "Your plan for “$job” is still waiting to be read."
            Kind.QUESTION, Kind.PICK -> "I still need your call on “$job”."
            Kind.STUCK -> "“$job” is still stuck, whenever you want to look at it."
        }
    }

    override suspend fun nextQuestion(job: Job, world: World): Question? {
        if (!ready()) return sample.nextQuestion(job, world)
        val aim = Interview.next(job) ?: return null
        // Without a question the plan just gets written. That is better than losing the request.
        return try {
            if (aim == Interview.Aim.PURPOSE || aim == Interview.Aim.ANYTHING) return Interview.instead(aim)?.copy(aim = aim.name)
            if (aim == Interview.Aim.CHANGE) {
                val clear = talker.choose(Interview.clear(job, world), "AB")[0]
                note("[clear %.2f]".format(clear))
                if (clear > Interview.CLEAR) return null
            }
            val prompt = Interview.ask(job, world, aim)
            for (n in 0..2) {
                val wrote = talker.say(prompt, most = 130, heat = .3f, seed = job.id + n * 31)
                Interview.question(wrote, aim)?.let { return it.copy(aim = aim.name) }
                note("[again: $wrote]")
            }
            Interview.instead(aim)?.copy(aim = aim.name)
        } catch (e: TalkFailed) { null }
    }

    override suspend fun name(job: Job, world: World): String? {
        if (!ready()) return sample.name(job, world)
        if (!Interview.subject(job)) return null
        return try {
            for (n in 0..1) { val wrote = talker.say(Interview.name(job), most = 12, heat = .2f, seed = job.id + n * 31); Interview.readName(wrote, job)?.let { return it }; note("[name again: $wrote]") }
            Interview.plainName(job)
        } catch (e: TalkFailed) { Interview.plainName(job) }
    }
}
