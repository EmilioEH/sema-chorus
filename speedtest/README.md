# Sema Test

A tiny Android app that answers four questions about the phone:

1. Can an ordinary app use the phone's **AI chip**?
2. How fast is each chip at **reading** and **writing** with the model Sema will use?
3. Do several agents at once get more done than one after the other?
4. Are the **answers** right on every chip, and with which engine setting?

It downloads the model you pick, runs [llama.cpp](https://github.com/ggml-org/llama.cpp)'s own speed tools on the AI chip, the graphics chip and the processor, and shows the answers in plain words. It also asks each chip to find a password in a long text, because a fast chip that gets the answer wrong is no use.

Nothing is sent anywhere. It downloads the model from Hugging Face, and the newest question list (`answers/answers.json`) from this repo, so a follow-up test needs no new install.

The engine is llama.cpp's official Snapdragon build (MIT license, included in the app).

## How to use it

1. Install the app and open **Sema Test**.
2. Tap **Download 2.6 GB (Wi-Fi)**, or **Use mobile data (5G / LTE) instead** if you aren't on Wi-Fi. The app shows how far it is and how long is left. The test button appears when the whole file has arrived and was checked.
3. Close other apps and tap **Run the test**. It takes about 5 minutes. Leave the screen open.
4. Tap **Copy the results**.

**Delete the model from this phone** gives the space back. The longer speed test is under **More**.

## A known fault

On this kind of AI chip, Qwen3.5 can give wrong answers when the engine shares memory with the chip ([llama.cpp issue 32994](https://github.com/ggml-org/llama.cpp/issues/32994)). `GGML_HEXAGON_HOSTBUF=0` fixed it for the people who reported it. The test asks the same questions with and without that setting.

## What is checked here

The engine can't run on an emulator, so the emulator covers the screens, a slow download, a damaged download, and stopping or closing the app during a test. `check-answers.py` asks the same questions on an ordinary processor, to be sure the questions are fair. The speeds and the chips' answers only come from a real phone.
