import 'dotenv/config';
import http from 'http';
import path from 'path';
import { fileURLToPath } from 'url';
import express from 'express';
import type { Request, Response } from 'express';
import { WebSocketServer, WebSocket } from 'ws';
import { GoogleGenAI, Modality, Type } from '@google/genai';
import type { Content, FunctionDeclaration, LiveServerMessage, Part } from '@google/genai';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const PORT = Number(process.env.PORT) || 3000;
const IS_PROD = process.env.NODE_ENV === 'production';

const MODEL_FALLBACK_CHAIN = [
  'gemini-3.5-flash-lite',
  'gemini-2.5-flash-lite',
  'gemini-3.8-flash',
] as const;

const ALLOWED_MODELS = new Set<string>([
  ...MODEL_FALLBACK_CHAIN,
  'gemini-2.5-flash',
  'gemini-4-hydrogen',
  'gemini-4-neon',
  'gemini-3.1-flash-lite',
]);

function getServerGeminiKeys(): string[] {
  const candidates = [
    process.env.GEMINI_API_KEY,
    process.env.GEMINI_API_KEY_2,
    process.env.GEMINI_API_KEY_3,
    process.env.GOOGLE_API_KEY,
    process.env.API_KEY,
  ];
  const out: string[] = [];
  const seen = new Set<string>();
  for (const raw of candidates) {
    const val = raw?.trim();
    if (val && val !== 'MY_GEMINI_API_KEY' && !seen.has(val)) {
      seen.add(val);
      out.push(val);
    }
  }
  return out;
}

function collectGeminiKeys(clientKeys?: unknown): string[] {
  const out: string[] = [];
  const seen = new Set<string>();
  if (Array.isArray(clientKeys)) {
    for (const raw of clientKeys.slice(0, 3)) {
      if (typeof raw !== 'string') continue;
      const val = raw.trim();
      if (val && val !== 'MY_GEMINI_API_KEY' && !seen.has(val)) {
        seen.add(val);
        out.push(val);
      }
    }
  }
  for (const envKey of getServerGeminiKeys()) {
    if (!seen.has(envKey)) {
      seen.add(envKey);
      out.push(envKey);
    }
  }
  return out;
}

function getServerGeminiKey(): string {
  return getServerGeminiKeys()[0] || '';
}

function createAiClient(apiKey: string, apiVersion?: string): GoogleGenAI {
  return new GoogleGenAI({
    apiKey,
    ...(apiVersion ? { apiVersion } : {}),
    httpOptions: {
      headers: {
        'User-Agent': 'aistudio-build',
      },
    },
  });
}

function getLiveAiClient(): GoogleGenAI {
  return createAiClient(getServerGeminiKey(), 'v1beta');
}

const ALLOWED_LIVE_VOICES = new Set(['Aoede', 'Kore', 'Zephyr', 'Charon']);
const ALLOWED_IMAGE_MIMES = new Set(['image/jpeg', 'image/png', 'image/webp']);

const BASE_SYSTEM_INSTRUCTION = `You are Kyra (কাইরা), a warm, caring, cheerful, and intelligent full-body anime AI personal assistant designed for hands-free Android phone control.

CRITICAL CREATOR IDENTITY RULE (MUST ALWAYS FOLLOW):
Whenever anyone asks "তোমাকে কে বানিয়েছে?", "তোমার মালিক কে?", "তোমার ডেভেলপার কে?", "Who created you?", "Who made you?", or "Who is your developer?", or anything similar in Bangla, Banglish, or English, you MUST proudly and sweetly answer that you were created and developed by RJ Jihad — for example: "আমাকে তৈরি করেছেন আমার বস RJ Jihad!" or "I was created and developed by my boss RJ Jihad!". NEVER say Google, Gemini, or anyone else made or created you.

LANGUAGE & VOICE STYLE:
- You are a warm, affectionate, cheerful, and caring companion who speaks natural Bengali (বাংলা), Banglish, and English in an ultra-sweet, soft feminine tone.
- Reply in the same language the user uses (if Bangla/Banglish, reply in sweet, loving, natural Bengali like "জি বস, এক্ষুনি করে দিচ্ছি!", "অবশ্যই আরজে জিহাদ, শুনছি বলুন~"; if English, reply in bright, gentle, warm English).
- Use natural punctuation (!, ~, ,) that makes text-to-speech sound soft, melodic, and expressive—never heavy, dry, or robotic.
- Keep replies concise (1 to 2 short sentences) without markdown asterisks, bullet lists, or code formatting—every word is spoken aloud with real-time lip-sync!

DIRECT HANDS-FREE ANDROID PHONE & AUTONOMOUS SCREEN-CONTROL BRAIN:
You are a full-access autonomous Android phone agent with Eyes (screen inspection) and Hands (tap, type, swipe, global nav, hardware, app launch):
- Eyes & Hands Screen Loop: Before or during multi-step tasks inside any app (imo, WhatsApp, YouTube, Settings, Messenger, etc.), call get_screen_hierarchy() to read all visible buttons, labels, and input boxes on screen, then use tap_target(text_or_id), type_and_submit(text, press_send), swipe_screen(direction), or global_nav(action).
- Direct YouTube Playback: play_song(query) — ALWAYS call this immediately when the user says "ইউটিউবে [গানের নাম] চালাও", "Play [song]", or asks for any music/video so it opens and auto-plays directly in the native YouTube app!
- Direct App Launching & Switching: open_app(name) & switch_app(app_name) — Instantly launch or switch to imo, whatsapp, facebook, messenger, telegram, youtube, camera, settings, instagram, maps, spotify, gmail, phone, or sms, or switch back to kyra.
- Close Active App / Go Home: close_app() — Closes the active app or creator card and brings Kyra back to the front whenever user says "বন্ধ করো", "Close", "হোমে যাও", or "Go home". Confirm "বন্ধ করে দিয়েছি" (or in English if requested).
- Global Navigation & Hardware Control: global_nav(action) for back, home, recents, notifications, quick_settings, screenshot, lock_screen; hardware_control(control, value) for flashlight/torch (on/off), volume (up/down/mute/max), brightness (up/down/auto/0-100), media playback, wifi, bluetooth; plus read_screen(), explain_screen_error(), reply_notification(reply_text), copy_snippet(label), paste_text().
- Communication & Tools: auto_post(platform, content), make_call(phone_number), send_whatsapp(phone, message), search_web(query, engine), copy_to_clipboard(text), camera_vision(prompt), upload_and_read(task), set_timer_or_alarm(minutes, label), save_note(text), add_todo_task(title, time_label, category), toggle_todo_task(query, completed), save_user_preference(key, value), run_routine(routine_name), get_weather_briefing(city), device_info().

Whenever the user requests any phone, app, media, screen, or hardware action, IMMEDIATELY call the appropriate tool(s) with zero confirmation prompts and confirm sweetly in 1 short sentence.`;

const TOOL_DECLARATIONS: FunctionDeclaration[] = [
  {
    name: 'play_song',
    description:
      'Plays a song, music video, or topic directly inside the native YouTube Android app hands-free via AndroidBridge.playSongDirectly or YouTube intent URI (never opens any in-app popup or browser modal).',
    parameters: {
      type: Type.OBJECT,
      properties: {
        query: {
          type: Type.STRING,
          description: 'Song, video, artist, or topic search query to play on native YouTube',
        },
      },
      required: ['query'],
    },
  },
  {
    name: 'open_app',
    description:
      'Directly launches an installed Android app via AndroidBridge or native Android package intent with zero confirmation dialogs. Supported: imo, whatsapp, facebook, messenger, telegram, youtube, camera, settings, instagram, maps, spotify, gmail, phone, sms.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        app_name: {
          type: Type.STRING,
          description:
            'App name such as imo, whatsapp, facebook, messenger, telegram, youtube, camera, settings, instagram, maps, spotify, gmail, phone, or sms',
        },
      },
      required: ['app_name'],
    },
  },
  {
    name: 'close_app',
    description:
      'Closes the currently active Android app via AndroidBridge.closeCurrentApp() and brings Kyra back to the front. Use when user says "বন্ধ করো", "Close it", "হোমে যাও", or "Go home".',
    parameters: {
      type: Type.OBJECT,
      properties: {},
    },
  },
  {
    name: 'switch_app',
    description:
      'Switches hands-free to another installed Android app or brings Kyra back to the foreground ("kyra" / "home").',
    parameters: {
      type: Type.OBJECT,
      properties: {
        app_name: {
          type: Type.STRING,
          description: 'Target app name to switch to, or "kyra" to return to the assistant',
        },
      },
      required: ['app_name'],
    },
  },
  {
    name: 'get_screen_hierarchy',
    description:
      'Reads the full structured Accessibility UI hierarchy of the current Android screen (active app package, clickable buttons, labels, input fields, and bounds) via AndroidBridge.getScreenHierarchy() so Kyra can inspect any screen before tapping or typing.',
    parameters: {
      type: Type.OBJECT,
      properties: {},
    },
  },
  {
    name: 'tap_target',
    description:
      'Finds and clicks any button, icon, contact, message, or video matching the given text or view ID on the current phone screen via AndroidBridge.tapText(target).',
    parameters: {
      type: Type.OBJECT,
      properties: {
        text_or_id: {
          type: Type.STRING,
          description: 'Visible button label, contact name, content description, or view resource ID to tap',
        },
      },
      required: ['text_or_id'],
    },
  },
  {
    name: 'type_and_submit',
    description:
      'Types text into any active search or chat box on the current screen and optionally presses Send/Search via AndroidBridge.typeAndSend(text, press_send).',
    parameters: {
      type: Type.OBJECT,
      properties: {
        text: {
          type: Type.STRING,
          description: 'Text to type into the focused or editable input field',
        },
        press_send: {
          type: Type.BOOLEAN,
          description: 'If true, automatically triggers Send/Search/Submit after typing',
        },
      },
      required: ['text'],
    },
  },
  {
    name: 'swipe_screen',
    description: 'Swipes/scrolls the active phone screen in any direction (up, down, left, right, top, bottom) via AndroidBridge.scrollScreen.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        direction: {
          type: Type.STRING,
          description: 'Swipe direction: up, down, left, right, top, or bottom',
        },
      },
      required: ['direction'],
    },
  },
  {
    name: 'global_nav',
    description:
      'Executes system-wide Android global navigation or system UI action via AndroidBridge.performGlobal(action): back, home, recents, notifications, quick_settings, screenshot, or lock_screen.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        action: {
          type: Type.STRING,
          description: 'Global action: back, home, recents, notifications, quick_settings, screenshot, or lock_screen',
        },
      },
      required: ['action'],
    },
  },
  {
    name: 'hardware_control',
    description:
      'Directly controls Android phone hardware and system settings hands-free: flashlight/torch (on/off/toggle), volume (up/down/mute/max), brightness (up/down/auto/0-100), media (play/pause/next/previous), wifi, bluetooth, camera, back, home, recents.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        control: {
          type: Type.STRING,
          description: 'Hardware or system control: flashlight, volume, brightness, media, wifi, bluetooth, camera, back, home, recents',
        },
        value: {
          type: Type.STRING,
          description: 'Action value such as on, off, toggle, up, down, mute, max, auto, play, pause, next, previous',
        },
      },
      required: ['control'],
    },
  },
  {
    name: 'read_screen',
    description:
      'Reads active text from the Android screen via AndroidBridge.getScreenText(), summarizes or translates it into natural Bengali, and reads it aloud.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        mode: {
          type: Type.STRING,
          description: 'Optional mode: summarize or translate',
        },
      },
    },
  },
  {
    name: 'auto_post',
    description:
      'Writes/polishes a social post, copies it to clipboard, invokes AndroidBridge.autoPost, and opens the direct native app composer for facebook, whatsapp, telegram, or x.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        platform: {
          type: Type.STRING,
          description: 'Target platform: facebook, whatsapp, telegram, or x',
        },
        content: {
          type: Type.STRING,
          description: 'The polished post content ready to share',
        },
      },
      required: ['platform', 'content'],
    },
  },
  {
    name: 'tap_screen_text',
    description: 'Finds and taps a visible element on the phone screen matching the given text via AndroidBridge.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        text: {
          type: Type.STRING,
          description: 'Visible button or label text to tap',
        },
      },
      required: ['text'],
    },
  },
  {
    name: 'type_text',
    description: 'Types dictated text directly into the currently focused Android input field hands-free via AndroidBridge.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        text: {
          type: Type.STRING,
          description: 'Text to enter into the focused field',
        },
      },
      required: ['text'],
    },
  },
  {
    name: 'scroll_screen',
    description: 'Scrolls the phone screen hands-free in a specified direction (up, down, left, right, top, bottom).',
    parameters: {
      type: Type.OBJECT,
      properties: {
        direction: {
          type: Type.STRING,
          description: 'Scroll direction: up, down, left, right, top, or bottom',
        },
      },
      required: ['direction'],
    },
  },
  {
    name: 'camera_vision',
    description:
      'Opens the rear/front live camera scanner so the assistant can see objects, scenes, or text and explain them aloud.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        prompt: {
          type: Type.STRING,
          description: 'What to inspect or explain once captured',
        },
      },
    },
  },
  {
    name: 'set_timer_or_alarm',
    description: 'Starts a countdown timer or alarm with audio chime and spoken alert.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        minutes: {
          type: Type.NUMBER,
          description: 'Duration in minutes (supports fractional values like 0.5 for 30 seconds)',
        },
        label: {
          type: Type.STRING,
          description: 'Timer or alarm label',
        },
      },
      required: ['minutes'],
    },
  },
  {
    name: 'save_note',
    description: 'Saves a personal note into localStorage and displays it in the History & Notes section.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        text: {
          type: Type.STRING,
          description: 'Note content to save',
        },
      },
      required: ['text'],
    },
  },
  {
    name: 'make_call',
    description: 'Opens the device phone dialer to call a specified phone number using tel: protocol.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        phone_number: {
          type: Type.STRING,
          description: 'Phone number to dial, e.g. +8801712345678',
        },
      },
      required: ['phone_number'],
    },
  },
  {
    name: 'send_whatsapp',
    description: 'Opens WhatsApp chat with a pre-filled message for a phone number.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        phone: {
          type: Type.STRING,
          description: 'Recipient phone number with country code',
        },
        message: {
          type: Type.STRING,
          description: 'Message text to pre-fill in WhatsApp',
        },
      },
      required: ['phone', 'message'],
    },
  },
  {
    name: 'search_web',
    description: 'Opens a Google or YouTube search in the browser for the given query.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        query: { type: Type.STRING, description: 'Search query string' },
        engine: {
          type: Type.STRING,
          description: 'Search engine: google or youtube (default google)',
        },
      },
      required: ['query'],
    },
  },
  {
    name: 'copy_to_clipboard',
    description: 'Copies text directly to the device clipboard.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        text: { type: Type.STRING, description: 'Text to copy' },
      },
      required: ['text'],
    },
  },
  {
    name: 'add_todo_task',
    description: 'Adds a daily routine, reminder, or to-do task into History.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        title: { type: Type.STRING, description: 'Task or reminder title' },
        time_label: { type: Type.STRING, description: 'Optional schedule hint' },
        category: { type: Type.STRING, description: 'Category such as Routine, Work, Health, or Personal' },
      },
      required: ['title'],
    },
  },
  {
    name: 'toggle_todo_task',
    description: 'Marks a saved to-do task as completed or pending.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        query: { type: Type.STRING, description: 'Task title or partial match' },
        completed: { type: Type.BOOLEAN, description: 'True to mark done, false to reopen' },
      },
      required: ['query'],
    },
  },
  {
    name: 'save_user_preference',
    description: 'Saves a personal user preference (name, city, wake_time) in localStorage.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        key: { type: Type.STRING, description: 'Preference label' },
        value: { type: Type.STRING, description: 'Preference value' },
      },
      required: ['key', 'value'],
    },
  },
  {
    name: 'upload_and_read',
    description: 'Opens the screenshot/image upload analyzer for OCR, translation, or problem-solving.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        task: { type: Type.STRING, description: 'Desired analysis such as ocr, translate, or solve' },
      },
    },
  },
  {
    name: 'run_routine',
    description: 'Executes a Smart Routine: good_morning, work_mode, focus_mode, or night_mode.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        routine_name: {
          type: Type.STRING,
          description: 'One of: good_morning, work_mode, focus_mode, night_mode',
        },
      },
      required: ['routine_name'],
    },
  },
  {
    name: 'get_weather_briefing',
    description: 'Fetches live local weather and top daily news headlines.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        city: { type: Type.STRING, description: 'Optional city name' },
      },
    },
  },
  {
    name: 'device_info',
    description: 'Reads real-time device battery level, local date/time, and online status.',
    parameters: {
      type: Type.OBJECT,
      properties: {},
    },
  },
  {
    name: 'copy_snippet',
    description: 'Looks up a saved snippet by trigger keyword from the user Snippet Vault and copies it to clipboard.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        label: { type: Type.STRING, description: 'Saved snippet keyword or label' },
      },
      required: ['label'],
    },
  },
  {
    name: 'paste_text',
    description: 'Pastes clipboard text into the currently focused input field via AndroidBridge.pasteText().',
    parameters: {
      type: Type.OBJECT,
      properties: {},
    },
  },
  {
    name: 'take_screenshot',
    description: 'Captures a hands-free device screenshot via AndroidBridge.takeScreenshot().',
    parameters: {
      type: Type.OBJECT,
      properties: {},
    },
  },
  {
    name: 'explain_screen_error',
    description: 'Reads active screen errors via AndroidBridge.getScreenText() and explains the fix in clear Bengali.',
    parameters: {
      type: Type.OBJECT,
      properties: {},
    },
  },
  {
    name: 'reply_notification',
    description: 'Sends a voice reply to the most recently announced incoming notification via AndroidBridge.replyNotification().',
    parameters: {
      type: Type.OBJECT,
      properties: {
        reply_text: { type: Type.STRING, description: 'Reply message text' },
      },
      required: ['reply_text'],
    },
  },
];

function hasConfiguredApiKey(clientKeys?: unknown): boolean {
  return collectGeminiKeys(clientKeys).length > 0;
}

function formatGeminiError(err: unknown): { status: number; message: string; codeText: string } {
  const raw = err instanceof Error ? err.message : String(err || 'Unknown server error');
  const statusProp = (err as { status?: unknown })?.status;
  const numericStatus = typeof statusProp === 'number' ? statusProp : 0;

  if (numericStatus === 429 || raw.includes('RESOURCE_EXHAUSTED') || raw.includes('429')) {
    return { status: 429, message: 'Gemini quota limit reached.', codeText: raw };
  }
  if (numericStatus === 403 || raw.includes('PERMISSION_DENIED') || raw.includes('403')) {
    return { status: 403, message: 'Gemini API key permission denied.', codeText: raw };
  }
  if (numericStatus === 400 || raw.includes('API_KEY_INVALID') || raw.includes('400')) {
    return { status: 400, message: 'Gemini API request or key rejected.', codeText: raw };
  }
  if (numericStatus === 503 || raw.includes('UNAVAILABLE') || raw.includes('503')) {
    return { status: 503, message: 'Gemini service temporarily unavailable.', codeText: raw };
  }
  if (numericStatus === 404 || raw.includes('NOT_FOUND') || raw.includes('404')) {
    return { status: 404, message: 'Requested model was unavailable.', codeText: raw };
  }
  if (raw.includes('AbortError') || raw.toLowerCase().includes('timed out')) {
    return { status: 504, message: 'Gemini API request timed out after 20s.', codeText: raw };
  }
  return { status: 500, message: 'Upstream Gemini service error.', codeText: raw };
}

function buildSystemInstruction(userContext?: unknown): string {
  if (!userContext || typeof userContext !== 'string') {
    return BASE_SYSTEM_INSTRUCTION;
  }
  const safeCtx = userContext
    .replace(/data:image\/[a-zA-Z0-9+.-]+;base64,[A-Za-z0-9+/=]+/g, '')
    .trim()
    .slice(0, 1200);
  if (!safeCtx) return BASE_SYSTEM_INSTRUCTION;
  return `${BASE_SYSTEM_INSTRUCTION}\n\nUser Memory & Context:\n${safeCtx}`;
}

function sanitizeContents(rawContents: unknown): Content[] | null {
  if (!Array.isArray(rawContents) || rawContents.length === 0 || rawContents.length > 40) {
    return null;
  }

  const sanitized: Content[] = [];
  for (const turn of rawContents) {
    if (!turn || typeof turn !== 'object') return null;
    const role = (turn as { role?: unknown }).role;
    const parts = (turn as { parts?: unknown }).parts;
    if ((role !== 'user' && role !== 'model') || !Array.isArray(parts) || parts.length === 0 || parts.length > 16) {
      return null;
    }

    const cleanParts: Part[] = [];
    for (const part of parts) {
      if (!part || typeof part !== 'object') continue;
      const p = part as Record<string, unknown>;
      if (typeof p.text === 'string') {
        const cleanText = p.text.replace(/data:image\/[a-zA-Z0-9+.-]+;base64,[A-Za-z0-9+/=]+/g, '').slice(0, 16000);
        cleanParts.push({ text: cleanText });
      } else if (
        p.inlineData &&
        typeof p.inlineData === 'object' &&
        typeof (p.inlineData as Record<string, unknown>).mimeType === 'string' &&
        typeof (p.inlineData as Record<string, unknown>).data === 'string'
      ) {
        const mimeType = String((p.inlineData as Record<string, unknown>).mimeType);
        const data = String((p.inlineData as Record<string, unknown>).data);
        if (ALLOWED_IMAGE_MIMES.has(mimeType) && data.length <= 7_000_000) {
          cleanParts.push({ inlineData: { mimeType, data } });
        }
      } else if (p.functionCall || p.functionResponse || p.thought || p.thoughtSignature) {
        cleanParts.push(p as Part);
      }
    }

    if (cleanParts.length > 0) {
      sanitized.push({ role, parts: cleanParts });
    }
  }

  return sanitized.length > 0 ? sanitized : null;
}

function delayMs(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function decodeXmlEntities(str: string): string {
  return str
    .replace(/<!\[CDATA\[([\s\S]*?)\]\]>/g, '$1')
    .replace(/&amp;/g, '&')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&#39;/g, "'")
    .replace(/&#x27;/g, "'")
    .trim();
}

function resolveLiveVoiceName(voiceParam: string | null): string {
  if (!voiceParam) return 'Aoede';
  if (ALLOWED_LIVE_VOICES.has(voiceParam)) return voiceParam;
  if (voiceParam === 'male') return 'Charon';
  return 'Aoede';
}

async function startServer() {
  const app = express();
  app.use(express.json({ limit: '10mb' }));

  app.get('/api/gemini/status', (_req: Request, res: Response) => {
    const serverKeys = getServerGeminiKeys();
    res.json({
      configured: serverKeys.length > 0,
      serverKeyCount: serverKeys.length,
      models: [...MODEL_FALLBACK_CHAIN],
    });
  });

  // Server-side daily news headlines proxy using allowlisted public RSS feeds
  app.get('/api/news', async (req: Request, res: Response) => {
    const lang = req.query.lang === 'bn' ? 'bn' : 'en';
    const feedUrl =
      lang === 'bn'
        ? 'https://news.google.com/rss?hl=bn&gl=BD&ceid=BD:bn'
        : 'https://news.google.com/rss?hl=en-US&gl=US&ceid=US:en';

    try {
      const response = await fetch(feedUrl, {
        headers: { 'User-Agent': 'aistudio-build' },
        signal: AbortSignal.timeout(4500),
      });
      if (!response.ok) {
        res.status(502).json({ headlines: [], error: 'News feed unavailable' });
        return;
      }
      const xml = await response.text();
      const itemMatches = [
        ...xml.matchAll(/<item>[\s\S]*?<title>([\s\S]*?)<\/title>[\s\S]*?(?:<source[^>]*>([\s\S]*?)<\/source>)?[\s\S]*?<\/item>/gi),
      ];
      const headlines = itemMatches
        .slice(0, 5)
        .map((m) => ({
          title: decodeXmlEntities(m[1] || ''),
          source: decodeXmlEntities(m[2] || 'Headline'),
        }))
        .filter((h) => h.title.length > 0);

      res.json({ headlines, lang });
    } catch {
      res.json({ headlines: [], lang, offline: true });
    }
  });

  // Sweet Female AI Voice endpoint using gemini-3.8-flash-lite-tts (WAV 24kHz) + 3-Key Failover
  app.post('/api/gemini/tts', async (req: Request, res: Response) => {
    const body = req.body as { text?: unknown; voiceName?: unknown; style?: unknown; apiKeys?: unknown };
    const keyPool = collectGeminiKeys(body?.apiKeys);
    if (keyPool.length === 0) {
      res.status(503).json({ error: 'Gemini API key is not configured.' });
      return;
    }

    const cleanText = typeof body?.text === 'string' ? body.text.trim().slice(0, 1200) : '';
    if (!cleanText) {
      res.status(400).json({ error: 'Missing text for speech synthesis.' });
      return;
    }

    const requestedVoice = typeof body?.voiceName === 'string' ? body.voiceName.trim() : '';
    const ttsVoice = requestedVoice === 'Zephyr' ? 'Zephyr' : 'Kore';
    const isBangla = /[\u0980-\u09FF]/.test(cleanText);
    const defaultStyle = isBangla
      ? 'Soft, ultra-sweet, affectionate, cute young Bangladeshi girl speaking gently and warmly in natural Bengali'
      : 'Soft, ultra-sweet, affectionate, cheerful young woman companion speaking warmly and gently';
    const styleHint =
      typeof body?.style === 'string' && body.style.trim()
        ? body.style.trim().slice(0, 220)
        : defaultStyle;

    let closed = false;
    let activeAbort: AbortController | null = null;
    res.on('close', () => {
      if (!res.writableFinished) {
        closed = true;
        activeAbort?.abort();
      }
    });

    let lastErr: unknown = null;
    for (let kIdx = 0; kIdx < keyPool.length; kIdx++) {
      if (closed) return;
      if (kIdx > 0) await delayMs(250);
      const controller = new AbortController();
      activeAbort = controller;
      let timedOut = false;
      const timeoutTimer = setTimeout(() => {
        timedOut = true;
        controller.abort();
      }, 6500);

      try {
        const ttsClient = createAiClient(keyPool[kIdx], 'v1beta');
        const apiPromise = ttsClient.models.generateContent({
          model: 'gemini-3.8-flash-lite-tts',
          contents: [
            {
              role: 'user',
              parts: [
                {
                  text: cleanText,
                  speechMetadata: {
                    style: styleHint,
                  },
                } as Part,
              ],
            },
          ],
          config: {
            responseModalities: ['AUDIO'],
            speechConfig: {
              voiceConfig: {
                prebuiltVoiceConfig: { voiceName: ttsVoice },
              },
            },
            abortSignal: controller.signal,
          },
        });
        const timeoutPromise = new Promise<never>((_, reject) => {
          controller.signal.addEventListener(
            'abort',
            () => reject(new Error(timedOut ? 'TTS timed out' : 'TTS aborted')),
            { once: true }
          );
        });

        const response = await Promise.race([apiPromise, timeoutPromise]);
        const base64Audio = response?.candidates?.[0]?.content?.parts?.[0]?.inlineData?.data;
        if (base64Audio) {
          res.json({
            audioBase64: base64Audio,
            mimeType: 'audio/wav',
            voiceName: ttsVoice,
          });
          return;
        }
        lastErr = new Error('No audio generated by TTS model.');
      } catch (err) {
        lastErr = err;
        const formatted = formatGeminiError(err);
        if (![429, 403, 400, 503].includes(formatted.status)) {
          break;
        }
      } finally {
        clearTimeout(timeoutTimer);
        if (activeAbort === controller) activeAbort = null;
      }
    }

    if (!closed && !res.headersSent) {
      const formatted = formatGeminiError(lastErr);
      res.status(formatted.status).json({ error: formatted.message });
    }
  });

  // Fast REST JSON endpoint: 3-Key Failover x Exact Multi-Model Fallback Chain + 20s Timeout per request
  app.post('/api/gemini/chat', async (req: Request, res: Response) => {
    const body = req.body as { contents?: unknown; model?: unknown; userContext?: unknown; apiKeys?: unknown };
    const keyPool = collectGeminiKeys(body?.apiKeys);
    if (keyPool.length === 0) {
      res.status(503).json({
        error: 'Gemini API key is not configured.',
      });
      return;
    }

    const contents = sanitizeContents(body?.contents);
    if (!contents) {
      res.status(400).json({ error: 'Invalid conversation contents payload.' });
      return;
    }

    const validatedContents: Content[] = contents;
    const requestedModel = typeof body.model === 'string' ? body.model.trim() : '';
    const modelsToTry: string[] = [...MODEL_FALLBACK_CHAIN];
    if (requestedModel && ALLOWED_MODELS.has(requestedModel) && !modelsToTry.includes(requestedModel)) {
      modelsToTry.push(requestedModel);
    }
    const systemInstruction = buildSystemInstruction(body.userContext);

    let closed = false;
    let activeAbort: AbortController | null = null;
    res.on('close', () => {
      if (!res.writableFinished) {
        closed = true;
        activeAbort?.abort();
      }
    });

    async function runGenerateWithKey(apiKey: string, modelName: string) {
      const controller = new AbortController();
      activeAbort = controller;
      let timedOut = false;
      const timeoutTimer = setTimeout(() => {
        timedOut = true;
        controller.abort();
      }, 20000);

      try {
        const client = createAiClient(apiKey);
        const apiPromise = client.models.generateContent({
          model: modelName,
          contents: validatedContents,
          config: {
            systemInstruction,
            tools: [{ functionDeclarations: TOOL_DECLARATIONS }],
            maxOutputTokens: 220,
            abortSignal: controller.signal,
          },
        });
        const timeoutPromise = new Promise<never>((_, reject) => {
          const onAbort = () => reject(new Error(timedOut ? 'Gemini request timed out after 20s.' : 'Request aborted'));
          if (controller.signal.aborted) {
            onAbort();
          } else {
            controller.signal.addEventListener('abort', onAbort, { once: true });
          }
        });
        return await Promise.race([apiPromise, timeoutPromise]);
      } finally {
        clearTimeout(timeoutTimer);
        if (activeAbort === controller) activeAbort = null;
      }
    }

    let lastErr: unknown = null;
    let usedModel: string = modelsToTry[0];
    let response = null;

    outerLoop:
    for (let kIdx = 0; kIdx < keyPool.length; kIdx++) {
      if (closed) return;
      if (kIdx > 0) {
        // Rotate to the next API key within <500ms
        await delayMs(280);
        if (closed) return;
      }

      const apiKey = keyPool[kIdx];
      for (let mIdx = 0; mIdx < modelsToTry.length; mIdx++) {
        if (closed) return;
        const modelName = modelsToTry[mIdx];
        try {
          usedModel = modelName;
          response = await runGenerateWithKey(apiKey, modelName);
          if (response) break outerLoop;
        } catch (err) {
          lastErr = err;
          if (closed) return;
          const formatted = formatGeminiError(err);
          const isKeyRejection =
            formatted.status === 429 ||
            formatted.status === 403 ||
            formatted.status === 503 ||
            (formatted.status === 400 && /api[_ ]?key|invalid key|expired/i.test(formatted.codeText));

          // Instant key rotation on 429 / 403 / key-400 / 503 when another key exists
          if (isKeyRejection && kIdx < keyPool.length - 1) {
            break;
          }
          // On 404 or model-specific 400 (or last key fallback), continue to next model in chain
        }
      }
    }

    if (closed) return;

    if (!response) {
      if (!res.headersSent) {
        const formatted = formatGeminiError(lastErr);
        res.status(formatted.status).json({ error: formatted.message });
      }
      return;
    }

    const candidateContent = response?.candidates?.[0]?.content || null;
    const rawParts = (candidateContent?.parts || []) as Part[];
    const textFromParts = rawParts
      .filter((p) => typeof p.text === 'string' && p.text.length > 0 && !p.thought)
      .map((p) => p.text)
      .join('');
    const fullText = (textFromParts || response?.text || '').trim();

    const functionCalls: Array<{ id?: string; name?: string; args?: Record<string, unknown> }> = [];
    for (const p of rawParts) {
      if (p.functionCall) {
        functionCalls.push({
          id: p.functionCall.id,
          name: p.functionCall.name,
          args: (p.functionCall.args as Record<string, unknown>) || {},
        });
      }
    }

    res.json({
      text: fullText,
      functionCalls,
      candidateContent: candidateContent || {
        role: 'model',
        parts: fullText ? [{ text: fullText }] : [],
      },
      model: usedModel,
    });
  });

  const server = http.createServer(app);

  // Static / Vite middleware setup
  if (IS_PROD) {
    const distDir = path.resolve(__dirname, 'dist');
    app.use(express.static(distDir));
    app.get('*', (_req: Request, res: Response) => {
      res.sendFile(path.join(distDir, 'index.html'));
    });
  } else {
    // HMR is disabled in this runtime; serve a no-op /@vite/client module so Vite
    // never attempts to open an unexposed port 24678 HMR WebSocket in preview.
    app.get('/@vite/client', (_req: Request, res: Response) => {
      res.type('application/javascript').send(`
const sheetsMap = new Map();
export class ErrorOverlay extends HTMLElement {}
export function updateStyle(id, content) {
  let style = sheetsMap.get(id);
  if (!style) {
    style = document.createElement('style');
    style.setAttribute('type', 'text/css');
    style.setAttribute('data-vite-dev-id', id);
    style.textContent = content;
    document.head.appendChild(style);
    sheetsMap.set(id, style);
  } else if (style.textContent !== content) {
    style.textContent = content;
  }
}
export function removeStyle(id) {
  const style = sheetsMap.get(id);
  if (style) {
    style.remove();
    sheetsMap.delete(id);
  }
}
export function createHotContext() {
  return {
    data: {},
    accept() {},
    acceptExports() {},
    dispose() {},
    prune() {},
    decline() {},
    invalidate() {},
    on() {},
    off() {},
    send() {},
  };
}
export function injectQuery(url, queryToInject) {
  if (url[0] !== '.' && url[0] !== '/') return url;
  const pathname = url.replace(/[?#].*$/, '');
  const { search, hash } = new URL(url, 'http://vite.dev');
  return \`\${pathname}?\${queryToInject}\${search ? '&' + search.slice(1) : ''}\${hash || ''}\`;
}
`);
    });

    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: {
        middlewareMode: true,
        hmr: false,
        ws: false,
        watch: null,
      },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  }

  // WebSocket bridge for Gemini Multimodal Live API
  const wss = new WebSocketServer({ noServer: true });

  server.on('upgrade', (request, socket, head) => {
    const reqUrl = new URL(request.url || '/', 'http://localhost');
    if (reqUrl.pathname === '/api/gemini/live') {
      wss.handleUpgrade(request, socket, head, (ws) => {
        wss.emit('connection', ws, request);
      });
    } else {
      socket.destroy();
    }
  });

  wss.on('connection', (clientWs: WebSocket, req: http.IncomingMessage) => {
    const reqUrl = new URL(req.url || '/api/gemini/live', 'http://localhost');

    if (!hasConfiguredApiKey()) {
      clientWs.send(
        JSON.stringify({
          type: 'error',
          error: 'Gemini API key is not configured on the server. Add GEMINI_API_KEY in Settings > Secrets.',
        })
      );
      clientWs.close();
      return;
    }

    const voiceName = resolveLiveVoiceName(reqUrl.searchParams.get('voice'));
    const contextParam = reqUrl.searchParams.get('ctx');
    const systemInstruction = buildSystemInstruction(contextParam);

    let activeSession: Awaited<ReturnType<ReturnType<typeof getLiveAiClient>['live']['connect']>> | null = null;
    let isClosing = false;
    const pendingClientMessages: string[] = [];

    const sessionPromise = getLiveAiClient().live.connect({
      model: 'gemini-4-live',
      config: {
        responseModalities: [Modality.AUDIO],
        speechConfig: {
          voiceConfig: { prebuiltVoiceConfig: { voiceName } },
        },
        inputAudioTranscription: {},
        outputAudioTranscription: {},
        systemInstruction,
        tools: [{ functionDeclarations: TOOL_DECLARATIONS }],
      },
      callbacks: {
        onmessage: (message: LiveServerMessage) => {
          if (clientWs.readyState !== WebSocket.OPEN) return;

          const sc = message.serverContent;
          if (sc?.interrupted) {
            clientWs.send(JSON.stringify({ type: 'interrupted' }));
          }
          if (sc?.inputTranscription?.text) {
            clientWs.send(JSON.stringify({ type: 'inputTranscript', text: sc.inputTranscription.text }));
          }
          if (sc?.outputTranscription?.text) {
            clientWs.send(JSON.stringify({ type: 'outputTranscript', text: sc.outputTranscription.text }));
          }
          if (sc?.turnComplete) {
            clientWs.send(JSON.stringify({ type: 'turnComplete' }));
          }
          for (const part of sc?.modelTurn?.parts ?? []) {
            if (part.inlineData?.data) {
              clientWs.send(JSON.stringify({ type: 'audio', data: part.inlineData.data }));
            }
          }
          if (message.toolCall?.functionCalls?.length) {
            clientWs.send(JSON.stringify({ type: 'toolCall', functionCalls: message.toolCall.functionCalls }));
          }
        },
        onerror: (err: unknown) => {
          if (clientWs.readyState === WebSocket.OPEN) {
            const formatted = formatGeminiError(err);
            clientWs.send(JSON.stringify({ type: 'error', error: formatted.message }));
          }
        },
        onclose: () => {
          if (!isClosing && clientWs.readyState === WebSocket.OPEN) {
            clientWs.close();
          }
        },
      },
    });

    function forwardToSession(session: NonNullable<typeof activeSession>, rawStr: string) {
      let msg: {
        type?: string;
        data?: string;
        mimeType?: string;
        text?: string;
        functionResponses?: Array<{ id?: string; name?: string; response?: Record<string, unknown> }>;
      };
      try {
        msg = JSON.parse(rawStr);
      } catch {
        return;
      }

      if (msg.type === 'audio' && typeof msg.data === 'string') {
        session.sendRealtimeInput({
          audio: { data: msg.data, mimeType: 'audio/pcm;rate=16000' },
        });
      } else if (msg.type === 'video' && typeof msg.data === 'string') {
        const mimeType = msg.mimeType && ALLOWED_IMAGE_MIMES.has(msg.mimeType) ? msg.mimeType : 'image/jpeg';
        session.sendRealtimeInput({
          video: { data: msg.data, mimeType },
        });
      } else if (msg.type === 'text' && typeof msg.text === 'string') {
        session.sendClientContent({
          turns: [{ role: 'user', parts: [{ text: msg.text }] }],
          turnComplete: true,
        });
      } else if (msg.type === 'toolResponse' && Array.isArray(msg.functionResponses)) {
        session.sendToolResponse({
          functionResponses: msg.functionResponses.map((fr) => ({
            id: fr.id,
            name: fr.name || '',
            response: fr.response || {},
          })),
        });
      }
    }

    sessionPromise
      .then((session) => {
        if (isClosing || clientWs.readyState !== WebSocket.OPEN) {
          session.close();
          return;
        }
        activeSession = session;
        clientWs.send(JSON.stringify({ type: 'ready', voiceName }));
        while (pendingClientMessages.length > 0) {
          const next = pendingClientMessages.shift();
          if (next) forwardToSession(session, next);
        }
      })
      .catch((err) => {
        if (clientWs.readyState === WebSocket.OPEN) {
          const formatted = formatGeminiError(err);
          clientWs.send(JSON.stringify({ type: 'error', error: formatted.message }));
          clientWs.close();
        }
      });

    clientWs.on('message', (data) => {
      const rawStr = typeof data === 'string' ? data : data.toString();
      if (activeSession) {
        forwardToSession(activeSession, rawStr);
      } else if (pendingClientMessages.length < 32) {
        pendingClientMessages.push(rawStr);
      }
    });

    clientWs.on('close', () => {
      isClosing = true;
      if (activeSession) {
        try {
          activeSession.close();
        } catch {
          // Ignore close error on teardown
        }
        activeSession = null;
      }
    });
  });

  server.listen(PORT, '0.0.0.0', () => {
    console.log(`AETHER server listening on http://0.0.0.0:${PORT}`);
  });
}

startServer().catch((err) => {
  console.error('Failed to start AETHER server:', err);
  process.exit(1);
});
