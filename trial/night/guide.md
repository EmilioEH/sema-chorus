# What Sema learned from its own mistakes

Each part is read before that kind of work. One line is one rule. Behind "from:" stands the mistake that it comes from, Sema doesn't read that.

## find
- Follow it both ways before you answer: where a new one is made and gets its first values, and where it is drawn or read. What he sees is often decided in only one of the two. from: half of the places found
- Two things can look alike in the app and have different code. Take the one he named, not the one whose name sounds closest. from: a divider of another bar taken for the one he meant

## plan
- Change only what he wrote. If he says "new" or "by default", change the place where a new one is made. Don't touch a line that everything passes through that he has already: what he made before keeps its look. from: old frames turned clear
- See who else uses the lines you change. A list, a color or a function that other parts share changes them all. If he named one part only, give that part its own. from: new colors showed up in every row
- Name only what you have read above: functions, fields, icons, colors. If you would have to guess a name or its type, put it into "missing". from: names that don't exist
- Go through the finished change once in your head, from his touch to what he sees. Every new parameter is handed over where the function is called, every new state has a tap that turns it on and one that turns it off, and it is saved where it changes. A chain with a hole in it does nothing. from: a fold button that nothing was behind
- No step for what happens by itself. Code that goes through a whole list shows a new entry without any change, and a helper that saves everything saves the new thing too. from: steps that nobody needed
- Take nothing away that he didn't mention. If a line, a divider or a button would go, say in the step that it stays. from: a divider disappeared

## write
- Use only names that stand in the lines above or in the step. Don't invent a function, a field or a color.
- Numbers of two kinds don't mix: compare and hand over Long with Long and Int with Int. If a name next to it is a Long, write .toLong() or 0L.
- return leaves a function. Inside the { } of a Column, Row, Box or any other part of the screen it doesn't build. Put it behind the last bracket of that part. from: 'return' is prohibited here
- If something has a short way that the code next to it uses already, write it the same way. from: a loop written anew ten times

## mend
- What code says is wrong can be a false alarm. Look first whether the change does it already. If it does, say so in "holds" and change nothing. from: a finished change was taken apart because of a false alarm
- Look for the one line that is missing or wrong. Don't add a second button, a second loop or a second state for something that is there. from: the same button twice
