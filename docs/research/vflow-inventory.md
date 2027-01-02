# vFlow inventory — every module, and what AutoHost does about it

Written 2026-12-30. vFlow registers 190 modules. This sorts all of them, so that "have we taken everything?" has an answer.
It adds to `vflow-review.md`.

**How far to trust it.** Each module was sorted by its id, English name, description and inputs, read from the source.
Its code was **not** all read; a module's code is read when its row is built. vFlow is GPL-2.0-or-later, AutoHost is
Apache-2.0: **no code is copied**, only ideas are reimplemented. Nothing was run.

## Build order

| Batch | What the person gets | State |
|---|---|---|
| V1 | Each step: try again, or carry on if it fails | built (not tried on a phone) |
| V2 | Read the screen: tap or wait for words seen on screen (OCR), tap or wait for a picture | built (not tried on a phone) |
| V3 | "Only if" and "Repeat" around steps; stop early | planned |
| V4 | Ask for text or a choice, remember values, simple sums and text changes, date and time | planned |
| V5 | More ways to start: text message, on-screen message, notification cleared, once on a date, internet back, then interval, restart, headphones, Bluetooth, app installed, sharing to AutoHost, calls | planned |
| V6 | More steps: short pop-up message, Do Not Disturb, brightness, web request, open a settings page, which app is in front, battery, screenshot, share, play a sound, call, send a text | planned |
| V7 | Editor: move down, copy, switch a step off, notes, what to do if it is already running | planned |
| V8 | AI: ask a question and use the answer; let AI carry out a task | planned |
| V9 | Optional power steps for phones set up with Shizuku, ADB or root | planned |

On 2026-12-30 the owner lifted the freeze on screen reading (OCR, image matching) and AI, and asked for the Shizuku and
root modules too, as long as AutoHost does not come to depend on them.

## Already in AutoHost

- Starts: `vflow.trigger.manual`, `vflow.trigger.time`, `vflow.trigger.battery`, `vflow.trigger.power`,
  `vflow.trigger.screen`, `vflow.trigger.wifi` (joining a named network), `vflow.trigger.notification`,
  `vflow.trigger.app_start`.
- Screen: `vflow.device.find.text`, `vflow.interaction.find_element`, `vflow.interaction.ui_selector`,
  `vflow.device.click`, `vflow.interaction.screen_operation`, `vflow.device.send_key_event`,
  `vflow.interaction.input_text`, `vflow.interaction.find_until`, `vflow.snippet.find_until`,
  `vflow.core.screen_operation`, `vflow.core.input_text`, `vflow.core.press_key`.
- Phone: `vflow.device.delay`, `vflow.system.launch_app`, `vflow.system.get_clipboard`, `vflow.system.set_clipboard`,
  `vflow.core.set_clipboard`, `vflow.core.get_clipboard`, `vflow.system.wake_screen`, `vflow.core.wake_screen`,
  `vflow.system.wake_and_unlock_screen`, `vflow.system.sleep_screen`, `vflow.core.sleep_screen`,
  `vflow.device.text_to_speech`, `vflow.device.vibration`, `vflow.device.flashlight`, `vflow.core.volume`,
  `vflow.notification.send_notification`, `vflow.notification.remove`.
- Flow and scripts: `vflow.logic.call_workflow`, `vflow.logic.return`, `vflow.system.js`, `vflow.system.lua` (Python
  and JavaScript tasks).

## Planned

- V2: `vflow.interaction.ocr`, `vflow.interaction.find_image`. AutoHost already has the engines (the `vision`
  capability: ML Kit text reading and picture matching); no macro step uses them yet.
- V3: `IfModule`, `ElseModule`, `EndIfModule`, `LoopModule`, `EndLoopModule`, `WhileModule`, `EndWhileModule`,
  `DoWhileModule`, `EndDoWhileModule`, `ForEachModule`, `EndForEachModule`, `vflow.logic.break_loop`,
  `vflow.logic.continue_loop`, `vflow.logic.stop_workflow`, `vflow.system.get_screen_state`,
  `vflow.core.screen_status`.
- V4: `ChooseFromMenuModule`, `MenuItemModule`, `EndMenuModule`, `vflow.logic.list.choose`, `vflow.data.input`,
  `vflow.variable.create`, `vflow.variable.modify`, `vflow.variable.get`, `vflow.variable.random`,
  `vflow.data.calculation`, `vflow.data.math_expression`, `vflow.data.text_processing`, `vflow.data.text_split`,
  `vflow.data.text_replace`, `vflow.data.text_extract`, `vflow.data.parse_json`, `vflow.data.get_current_time`.
- V5: `vflow.trigger.sms`, `vflow.trigger.interval`, `vflow.trigger.share`, `vflow.trigger.app_switch`,
  `vflow.trigger.app_package`, `vflow.trigger.bluetooth`, `vflow.trigger.call`.
- V6: `vflow.device.toast`, `vflow.data.quick_view`, `vflow.system.do_not_disturb`, `vflow.system.brightness`,
  `vflow.network.http_request`, `vflow.system.invoke`, `vflow.system.share`,
  `vflow.interaction.get_current_activity`, `vflow.system.get_battery_status`, `vflow.system.capture_screen`,
  `vflow.core.capture_screen`, `vflow.device.play_audio`, `vflow.device.call_phone`, `vflow.system.read_sms`,
  `vflow.notification.find`, `vflow.network.get_ip`, `vflow.system.systeminfo`, `vflow.system.get_usage_stats`,
  `vflow.core.volume_state`.
- V7: `vflow.data.comment`.
- V8: `vflow.ai.completion`, `vflow.ai.agent`, `vflow.ai.autoglm`. AutoHost already has a model gateway (`core/llm`) and
  an agent runtime (`runtime/agent`). AI stays off until the person turns it on (AGENTS.md rule 7).

## Later: needs a phone to judge, or a new permission

| vFlow | Why not yet |
|---|---|
| `vflow.trigger.element` | Watching every screen change costs battery and can fire again and again; needs a phone |
| `vflow.trigger.backtap`, `vflow.trigger.pose` | Sensors running all day; battery cost unknown |
| `vflow.trigger.key_event` | vFlow needs Shizuku or root; AutoHost could offer holding a volume key, needs a phone |
| `vflow.trigger.location`, `vflow.system.location_range_check` | Needs background location permission |
| `vflow.trigger.clipboard` | Android 10+ lets only the keyboard read the clipboard in the background |
| `vflow.trigger.voice_template`, `vflow.device.speech_to_text`, `vflow.device.record_audio` | Microphone in the background |
| `vflow.device.take_photo` | Camera permission is not asked for yet |
| `CreateActivityModule`, `ShowActivityModule`, `EndActivityModule`, `CreateFloatWindowModule`, `ShowFloatWindowModule`, `EndFloatWindowModule`, `OnUiEventModule`, `EndOnUiEventModule`, `vflow.ui.component.text`, `vflow.ui.component.input`, `vflow.ui.component.button`, `vflow.ui.component.switch`, `vflow.ui.component.listpicker`, `vflow.ui.screen_flash`, `vflow.ui.interaction.update`, `vflow.ui.interaction.get_value`, `vflow.ui.interaction.exit` | Building your own screens is a large feature of its own |

## V9: optional, needs Shizuku, ADB or root

The rule: these are extras. No ordinary step, start or screen may require them; the step list marks them as needing extra
setup; without that setup they fail with a plain reason and the rest of AutoHost works as before. Where a normal way
exists (open the settings page, then tap), that stays the main way. `capabilities/shell` already has Shizuku, ADB and
root transports. The modules: `vflow.system.close_app`,
`vflow.system.launch_shortcut`, `vflow.system.wifi`, `vflow.system.bluetooth`, `vflow.system.mobile_data`,
`vflow.system.darkmode`, `vflow.system.screen_rotation`, `vflow.core.wifi`, `vflow.core.wifi_state`,
`vflow.core.bluetooth`, `vflow.core.bluetooth_state`, `vflow.core.hotspot`, `vflow.core.hotspot_state`,
`vflow.core.nfc`, `vflow.core.nfc_state`, `vflow.core.force_stop_app`, `vflow.core.shell_command`,
`vflow.core.touch_replay`, `vflow.core.uinput_screen_operation`, `vflow.shizuku.shell_command`.
Where Android has a settings panel (Wi-Fi, Bluetooth, mobile data), V6's "open a settings page" plus taps covers it
without any of them.

## Not taking

| vFlow | Why |
|---|---|
| `vflow.integration.flclash`, `vflow.integration.clash_meta`, `vflow.integration.ithome_check_in`, `vflow.shizuku.alipay_shortcuts`, `vflow.shizuku.wechat_shortcuts`, `vflow.shizuku.coloros_shortcuts`, `vflow.shizuku.gemini_shortcut`, `vflow.interaction.operit` | One app each; AGENTS.md rule 8 |
| `vflow.network.bark_push`, `vflow.network.discord_push`, `vflow.network.webhook_push`, `vflow.network.telegram_push`, `vflow.feishu.send_message`, `vflow.feishu.get_message_history`, `vflow.network.feishu_upload` | The V6 web request reaches any of them |
| `vflow.data.base64`, `vflow.data.hash`, `vflow.data.url_codec`, `vflow.data.aes`, `vflow.data.des`, `vflow.data.rc4`, `vflow.data.sm4`, `vflow.data.parse_xml`, `vflow.data.parse_html`, `vflow.data.file_operation` | A few lines in a Python script |
| `vflow.file.import_image`, `vflow.file.save_image`, `vflow.file.adjust_image`, `vflow.file.scale_image`, `vflow.file.rotate_image`, `vflow.file.apply_mask` | Image editing, not phone automation |
| `vflow.trigger.gkd` | Runs other people's rule subscriptions |
| `vflow.variable.load`, `vflow.system.find_installed_app`, `vflow.logic.jump` | "Run another task" hands values over; the app is chosen from a list; jumps make a macro unreadable |
| `vflow.network.webview` | AutoHost has its own browser, which is frozen |

## App features outside the modules

Seen as file names only, **not read yet**: folders, import and export with a clash dialog, run from the editor with the
running step lit, copy and paste of steps, global variables, what happens when a macro is already running, home-screen
widget, quick-settings tile, pinned shortcut, floating panel, run log export, crash reports, keeping accessibility alive,
permission guide, searching steps, onboarding, a shared-workflow store (not taking: other people's automations).
