# BCREnhancer

An Android viewer and player for call recordings created by [BCR (Basic Call Recorder)](https://github.com/chenxiaolong/BCR), with Gemini-based speech-to-text transcription and call summarization.

<img width="692" height="708" alt="image" src="https://github.com/user-attachments/assets/d287707b-dede-4288-9d12-ac28a086e9a3" />


## Features

- Reads recordings directly from your BCR output folder via SAF (Storage Access Framework).
- Parses custom BCR filename templates.
- Built-in player with playback speed (0.75x - 2.0x), seek bar, 10s skip, and favorites.
- Filter recordings by name, phone number, date range, direction, or favorites.
- Long-press to share or permanently delete multiple files.
- Pull-to-refresh, dark mode, and English / Korean language switching.
- Optional AI transcription and follow-up Q&A using your own Gemini API key (BYOK):
  - Transcribes audio in the original spoken language with speaker labels, timestamps, and a short summary.
  - Tap any transcript bubble to jump straight to that timestamp in the recording.
  - Ask follow-up questions (e.g. account numbers, meeting times) against the saved transcript.

## Setup

1. Install the APK from [Releases](../../releases) (Android 7.0+ / API 24+).
2. Open the app and pick the folder where BCR saves your recordings. (BCR's default location inside `Android/data` cannot be accessed via SAF, so set BCR's output directory to a folder outside `Android/data`)
3. If you changed BCR's filename format, copy the same template into **Settings → Filename Template**.
4. *(Optional)* To enable AI transcription, get a key from [Google AI Studio](https://aistudio.google.com/apikey) and enter it in **Settings → BYOK (Gemini AI)**.

## Privacy & Notes

- Without an API key, the app makes no network requests at all.
- Your Gemini API key is encrypted with Android Keystore and excluded from Android Auto Backup.
- Audio files uploaded to Gemini for transcription are deleted from Gemini servers immediately after processing. Cached transcripts are stored locally on the device and excluded from cloud backup.
- Follow-up questions only send the cached text transcript, not the audio file.
- The default model is `gemini-flash-lite-latest` and can be changed in Settings. Note that Google's free API tier may use submitted data to improve their models; use a billing-enabled key if that matters to you.
