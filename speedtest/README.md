# Sema Speed Test

A tiny Android app that answers three questions about the phone:

1. Can an ordinary app use the phone's **AI chip**?
2. How fast is each chip at **reading** and **writing** with the model Sema will use?
3. Do several agents at once get more done than one after the other?

It downloads the model you pick, runs [llama.cpp](https://github.com/ggml-org/llama.cpp)'s own speed tools on the AI chip, the graphics chip and the processor, and shows the answers in plain words. It also asks each chip to find a password in a long text, because a fast chip that gets the answer wrong is no use.

Nothing is sent anywhere. The only download is the model, from Hugging Face.

The engine is llama.cpp's official Snapdragon build (MIT license, included in the app).

## How to use it

1. Install the app and open **Sema Speed Test**. If an older version is installed, uninstall it first.
2. Tap **Download 2.6 GB** (over Wi-Fi). The app shows how far it is and how long is left. The test button appears when the whole file has arrived and was checked.
3. Unplug the phone, close other apps and tap **Run the test**. It takes about 10 minutes. Leave the screen open.
4. Tap **Copy the results**.

**Delete the model from this phone** gives the space back.

The engine can't run on an emulator, so the checks here cover the screens, a slow download, a damaged download, and stopping or closing the app during a test. The speeds only come from a real phone.
