# vFlow inventory — every module, and what AutoHost does about it

Written 2026-12-30. vFlow registers 190 modules. This sorts all of them, so that "have we taken everything?" has an answer.
It adds to `vflow-review.md`.

**How far to trust it.** Each module was sorted by its id, English name, description and inputs, read from the source.
Its code was **not** all read; a module's code is read when its row is built. vFlow is GPL-2.0-or-later, AutoHost is
Apache-2.0: **no code is copied**, only ideas are reimplemented. Nothing was run.

## Build order

| Batch | What the person gets | State |
|---|---|---|
| V1 | Each step: try again, or carry on if it fails | building |
| V2 | "Only if" and "Repeat" around steps; stop early | planned |
| V3 | Ask for text or a choice, remember values, simple sums and text changes, date and time | planned |
| V4 | More ways to start: text message, on-screen message, notification cleared, once on a date, internet back, then interval, restart, headphones, Bluetooth, app installed, sharing to AutoHost, calls | planned |
| V5 | More steps: short pop-up message, Do Not Disturb, brightness, web request, open a settings page, which app is in front, battery, screenshot, share, play a sound, call, send a text | planned |
| V6 | Editor: move down, copy, switch a step off, notes, what to do if it is already running | planned |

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

- V2: `IfModule`, `ElseModule`, `EndIfModule`, `LoopModule`, `EndLoopModule`, `WhileModule`, `EndWhileModule`,
  `DoWhileModule`, `EndDoWhileModule`, `ForEachModule`, `EndForEachModule`, `vflow.logic.break_loop`,
  `vflow.logic.continue_loop`, `vflow.logic.stop_workflow`, `vflow.system.get_screen_state`,
  `vflow.core.screen_status`.
- V3: `ChooseFromMenuModule`, `MenuItemModule`, `EndMenuModule`, `vflow.logic.list.choose`, `vflow.data.input`,
  `vflow.variable.create`, `vflow.variable.modify`, `vflow.variable.get`, `vflow.variable.random`,
  `vflow.data.calculation`, `vflow.data.math_expression`, `vflow.data.text_processing`, `vflow.data.text_split`,
  `vflow.data.text_replace`, `vflow.data.text_extract`, `vflow.data.parse_json`, `vflow.data.get_current_time`.
- V4: `vflow.trigger.sms`, `vflow.trigger.interval`, `vflow.trigger.share`, `vflow.trigger.app_switch`,
  `vflow.trigger.app_package`, `vflow.trigger.bluetooth`, `vflow.trigger.call`.
- V5: `vflow.device.toast`, `vflow.data.quick_view`, `vflow.system.do_not_disturb`, `vflow.system.brightness`,
  `vflow.network.http_request`, `vflow.system.invoke`, `vflow.system.share`,
  `vflow.interaction.get_current_activity`, `vflow.system.get_battery_status`, `vflow.system.capture_screen`,
  `vflow.core.capture_screen`, `vflow.device.play_audio`, `vflow.device.call_phone`, `vflow.system.read_sms`,
  `vflow.notification.find`, `vflow.network.get_ip`, `vflow.system.systeminfo`, `vflow.system.get_usage_stats`,
  `vflow.core.volume_state`.
- V6: `vflow.data.comment`.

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

## Needs Shizuku, ADB or root

The owner wants ADB to be optional, so these can only ever be extras, clearly marked: `vflow.system.close_app`,
`vflow.system.launch_shortcut`, `vflow.system.wifi`, `vflow.system.bluetooth`, `vflow.system.mobile_data`,
`vflow.system.darkmode`, `vflow.system.screen_rotation`, `vflow.core.wifi`, `vflow.core.wifi_state`,
`vflow.core.bluetooth`, `vflow.core.bluetooth_state`, `vflow.core.hotspot`, `vflow.core.hotspot_state`,
`vflow.core.nfc`, `vflow.core.nfc_state`, `vflow.core.force_stop_app`, `vflow.core.shell_command`,
`vflow.core.touch_replay`, `vflow.core.uinput_screen_operation`, `vflow.shizuku.shell_command`.
Where Android has a settings panel (Wi-Fi, Bluetooth, mobile data), V5's "open a settings page" plus taps covers it.

## Not taking

| vFlow | Why |
|---|---|
| `vflow.integration.flclash`, `vflow.integration.clash_meta`, `vflow.integration.ithome_check_in`, `vflow.shizuku.alipay_shortcuts`, `vflow.shizuku.wechat_shortcuts`, `vflow.shizuku.coloros_shortcuts`, `vflow.shizuku.gemini_shortcut`, `vflow.interaction.operit` | One app each; AGENTS.md rule 8 |
| `vflow.network.bark_push`, `vflow.network.discord_push`, `vflow.network.webhook_push`, `vflow.network.telegram_push`, `vflow.feishu.send_message`, `vflow.feishu.get_message_history`, `vflow.network.feishu_upload` | The V5 web request reaches any of them |
| `vflow.data.base64`, `vflow.data.hash`, `vflow.data.url_codec`, `vflow.data.aes`, `vflow.data.des`, `vflow.data.rc4`, `vflow.data.sm4`, `vflow.data.parse_xml`, `vflow.data.parse_html`, `vflow.data.file_operation` | A few lines in a Python script |
| `vflow.file.import_image`, `vflow.file.save_image`, `vflow.file.adjust_image`, `vflow.file.scale_image`, `vflow.file.rotate_image`, `vflow.file.apply_mask` | Image editing, not phone automation |
| `vflow.trigger.gkd` | Runs other people's rule subscriptions |
| `vflow.variable.load`, `vflow.system.find_installed_app`, `vflow.logic.jump` | "Run another task" hands values over; the app is chosen from a list; jumps make a macro unreadable |
| `vflow.network.webview` | AutoHost has its own browser, which is frozen |

## Blocked by the freeze on "Labs" (AGENTS.md): the owner's call

`vflow.interaction.ocr` and `vflow.interaction.find_image` (AutoHost's vision capability), `vflow.ai.agent`,
`vflow.ai.autoglm`, `vflow.ai.completion`.

## App features outside the modules

Seen as file names only, **not read yet**: folders, import and export with a clash dialog, run from the editor with the
running step lit, copy and paste of steps, global variables, what happens when a macro is already running, home-screen
widget, quick-settings tile, pinned shortcut, floating panel, run log export, crash reports, keeping accessibility alive,
permission guide, searching steps, onboarding, a shared-workflow store (not taking: other people's automations).
