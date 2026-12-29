package com.emilioeh.semachorus.ai

import com.emilioeh.semachorus.*
import com.emilioeh.semachorus.talk.Prompts
import com.emilioeh.semachorus.talk.TalkFailed
import com.emilioeh.semachorus.talk.Talker

/**
 * Sema's own voice: Gemma 4 E2B on the phone. It answers you and asks the first question. Until the model is
 * downloaded, and for planning, building and checking, [sample] still makes things up.
 *
 * A message takes two short turns. First the model says what the message means, by picking from a list that the app
 * wrote. Then, only if you were asking or talking, it writes the answer. Your request itself is never reworded: the
 * planner gets your exact words.
 */
class GemmaBrain(private val talker: Talker, private val sample: Brain, private val ready: () -> Boolean, private val now: () -> Long = System::currentTimeMillis) : Brain by sample {
    // Only when that is all you say. "Wait, what does step 2 do?" is a question.
    private val pause = Regex("^(please )?(pause|stop|hold on|wait)( please| now| it| that| the work| working)*[.! ]*$", RegexOption.IGNORE_CASE)
    private val goOn = Regex("^(please )?(resume|continue|go on|carry on|keep going)( please| now| the work| working)*[.! ]*$", RegexOption.IGNORE_CASE)

    override suspend fun reply(said: Msg, world: World): Reply {
        if (!ready()) return sample.reply(said, world)
        val question = world.chat.firstOrNull { it.id == said.replyTo }?.takeIf { it.await != null }
        // These need no AI, so they are right every time.
        Fixed.firstWords(said, world)?.let { return it }
        if (question != null && said.text in question.chips) return Reply("", does = Does.TakeAsAnswer)
        if (pause.matches(said.text)) return Fixed.paused
        if (goOn.matches(said.text)) return Fixed.goingOn
        if (question == null && Prompts.isOverview(said.text)) return Reply(world.report(said.projectId))
        return try {
            val meanings = Prompts.meanings(said, world)
            val means = Prompts.decide(said, world, meanings, talker.choose(Prompts.pick(said, world, meanings, now()), Prompts.letters(meanings.size)))
            when (val does = means.does) {
                null, Does.Nothing -> Reply(means.reply ?: Prompts.clean(talker.say(Prompts.answer(said, world, now(), means.chat))).ifBlank { "I don't have an answer to that." })
                Does.AskWhere -> Fixed.askWhere(world)
                is Does.Pause -> if (does.on) Fixed.paused else Fixed.goingOn
                else -> Reply("", does = does)
            }
        } catch (e: TalkFailed) { Reply(e.message!!) }
    }

    override suspend fun firstQuestion(job: Job, world: World): Question? {
        if (!ready()) return sample.firstQuestion(job, world)
        // Without a question the plan just gets written. That is better than losing the request.
        return try { Prompts.question(talker.say(Prompts.firstQuestion(job, world), most = 90)) } catch (e: TalkFailed) { null }
    }
}
