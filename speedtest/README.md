# Sema Speed Test

A tiny Android app that answers three questions about the phone:

1. Can an ordinary app use the phone's **AI chip**?
2. How fast is each chip at **reading** and **writing** with the model Sema will use?
3. Do several agents at once get more done than one after the other?

It downloads the model you pick, runs [llama.cpp](https://github.com/ggml-org/llama.cpp)'s own speed tools on the AI chip, the graphics chip and the processor, and shows the answers in plain words. It also asks each chip to find a password in a long text, because a fast chip that gets the answer wrong is no use.

Nothing is sent anywhere. The only download is the model, from Hugging Face.

The engine is llama.cpp's official Snapdragon build (MIT license, included in the app).
