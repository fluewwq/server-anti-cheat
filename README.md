# Aegis Anti-Cheat Suite

A modular Paper anti-cheat plugin suite with configurable behavior heuristics, staff alerts, moderation commands, and automatic setup of Paper's built-in Anti-Xray.

## Suite modules

The modules ship together in **one plugin jar** so installing and updating the suite stays simple:

- **Aegis Vanguard** — melee aim/rate, reach, autoclicker timing, target-switching, mace/bow damage, and velocity-response signals.
- **Aegis Warden** — flight setback plus movement, speed, airborne movement, timer-like event rate, and item-use movement signals.
- **Aegis Veil** — custom ore-mining-pattern heuristics plus safe setup of Paper Anti-Xray in `config/paper-world-defaults.yml`; the actual chunk obfuscation uses Paper's native engine.
- **Aegis Bastion** — block action, scaffold-like placement, inventory, crystal, anchor, totem signals and staff alerts/moderation commands.

These are named feature modules, not four separate plugin jars.

## Compatibility

- **Server:** Paper 1.21.11 or newer, Java 21 or newer.
- **Clients:** Clients supported by the server. To let older Minecraft clients connect to a newer server, install a compatible ViaVersion setup; this plugin does not translate protocols itself.
- This is not a universal plugin for every Minecraft server implementation or every historical server release. It targets the Paper API for 1.21.11+.

## Build and install

Build the plugin with Maven:

```sh
mvn package
```

Copy `target/server-anti-cheat-1.0.0.jar` to the server's `plugins/` directory, then start Paper. It creates `plugins/ServerAntiCheat/config.yml` on first startup. Aegis Veil will safely merge Anti-Xray settings into Paper's generated `config/paper-world-defaults.yml`, preserving unrelated settings and creating `paper-world-defaults.yml.aegis-backup` before its first edit. **Restart Paper once after the first configuration update** so Paper loads the new world defaults. The plugin does not download, install, or replace Paper itself.

## Combat checks

The combat heuristic samples player attacks over a rolling time window. It considers attack rate, aim angle to the target, and how consistently hits stay within the configured aim tolerance. A threshold crossing increases a violation level, sends an alert to the console and online staff, and kicks the player once the configured violation level is reached.

The flight heuristic samples movement each server tick. Sustained hovering or continued upward movement while airborne triggers an alert and a setback to the player's last grounded position; repeated flags can kick. It ignores players allowed to fly and exempts vehicles, gliding, swimming, climbing, creative/spectator modes, and levitation, slow-falling, or jump-boost effects.

Additional rate heuristics report unusually fast movement updates (timer), horizontal/airborne movement (speed/strafe), movement while using an item (no-slow), block breaking/placing, end-crystal hits, respawn-anchor interactions, and totem activations. These are rate signals, **not definitive cheat detection**; custom game mechanics and high-speed building or combat can trigger them. They're alerts-only by default (`checks.kick-violation-level: 0`). Grant `serveranticheat.bypass.fly` or `serveranticheat.bypass.movement` only to trusted players. Test all thresholds with your other plugins before enabling kicks.

Additional combat heuristics check for very high mace base damage without a smash-height fall, very high arrow base damage from a low-force bow shot, and weak horizontal movement after a player-applied velocity. They send staff alerts through the same checks system and are alerts-only by default. These checks are deliberately conservative approximations: armor, enchantments, collisions, knockback resistance, custom items, and other plugins can affect the measurements. Tune them on a staging server; they cannot guarantee detection of every damage or velocity modification.

Other checks cover long reach against players (distance to the target hitbox), unusually regular high-rate landed hits (autoclicker signal), rapid hits across several player targets (multi-target aura signal), airborne block placement beneath the player (scaffold signal), and very rapid inventory clicks. These are alerts, not proof: lag, combat, parkour, and accessibility tools can produce similar behavior.

No server-side plugin can reliably determine which client mod is installed. These checks are behavioral signals, not proof of Wurst, Meteor, Vape, or any other named client. Latency, accessibility tools, unusual play styles, and server conditions can affect the measurements. Tune the thresholds on a test server before enabling automatic kicks for a live community. Staff should review alerts and use `/sac check` before taking additional action.

Defaults are intentionally conservative. The detector requires a sustained, unusually fast stream of highly accurate attacks. It does not claim to detect every cheat or guarantee zero false positives.

## Commands and permissions

| Command | Description | Permission |
| --- | --- | --- |
| `/sac alerts` | Toggle your live detection alerts (on by default) | `serveranticheat.alerts` |
| `/sac check <player>` | View a player's combat, flight, and per-check violation levels | `serveranticheat.admin` |
| `/sac modules` | Show suite modules | none |
| `/sac xray [install]` | Merge Paper Anti-Xray world defaults | `serveranticheat.admin` |
| `/sac reload` | Reload `config.yml` | `serveranticheat.admin` |

The command has the aliases `/aegis` and `/serveranticheat`. Operators receive the admin and alert permissions by default.

## Aegis Veil: automatic X-ray setup

At startup, Aegis Veil safely edits the Paper-generated `config/paper-world-defaults.yml` under the root `anticheat.anti-xray` section. It enables engine mode 2, disables the permission bypass, enables commonly mined overworld and Nether ores as hidden blocks, and ensures normal stone/deepslate/netherrack replacements. This configuration installer and the ore-mining heuristic are custom code in this project; the actual chunk-data obfuscation engine is Paper's built-in implementation, not a reimplementation of Paper internals. It updates only those settings, keeps existing unrelated keys and comments, and backs up the original file before its first edit. The automatic settings target Paper's world defaults; world-specific overrides may still need updating individually.

Configure `xray.auto-configure-paper: false` to disable automatic file edits. `/sac xray install` reapplies the managed settings and reports any error. Configure `xray.max-block-height` as a positive multiple of 16. The managed `use-permission: false` setting means even players with Paper's Anti-Xray bypass permission do not bypass obfuscation.

Paper Anti-Xray prevents common ore ESP by obfuscating chunk data before it reaches clients; it cannot protect every block or defeat every inference method, such as locating ores by mining patterns or exploiting unrelated server/client bugs. Read Paper's [Anti-Xray documentation](https://docs.papermc.io/paper/anti-xray/) before customizing it. Aegis Veil requires Paper; it cannot provide this feature on Spigot or another server implementation.

Aegis Veil also tracks up to 4,096 recent stone-like blocks and distinct nearby diamond, emerald, and ancient-debris ore clusters per player in a rolling window. It alerts staff when both the ore-vein count and vein-to-stone rate exceed configured thresholds. This is a **custom statistical signal only**—it does not cancel mining or kick players, and it cannot prove X-ray use. Lucky caves, custom worlds, and mining plugins can resemble the signal.

## Requested basic checks

| Check | What this suite can observe | Action |
| --- | --- | --- |
| Fly | Sustained unauthorized hover/ascent | Setback; repeated violations can kick |
| Speed | Excess horizontal movement over the configured sample | Set movement back for that move and alert |
| Reach | Melee hit farther than the configured target-hitbox distance | Cancel hit and alert |
| KillAura | Fast/accurate melee and repeated target changes | Alert heuristic; not proof |
| NoFall | Only a long-fall damage event with abnormally low base damage | Alert; a fall with no server damage event is not detectable here |
| FastBreak | Block-break event rate above configured maximum | Cancel break and alert |
| FastPlace | Block-place event rate above configured maximum | Cancel placement and alert |
| Jesus | Repeated stable horizontal moves over water without normal swimming | Set movement back and alert |
| Spider | Repeated upward moves alongside solid walls without normal climbing | Set movement back and alert |
| NoClip | Requested movement whose player bounding box overlaps solid blocks | Set movement back and alert |
| BadPackets | Raw malformed packet data | Not available through Paper's normal event API; requires packet-level integration |
| Dupe | Invalid raw inventory transaction packets or exploit-specific state | Not reliably available through normal Paper events; Paper validates inventory transactions itself |
| XRay | Common hidden-ore visibility | Paper Anti-Xray obfuscation through Aegis Veil |

Movement and action cutoffs are configurable and can conflict with custom mechanics, lag, or unusual terrain. Try these checks with your gameplay plugins and representative players before relying on setbacks or enabling automatic kicks.

## Configuration

`plugins/ServerAntiCheat/config.yml`:

```yaml
xray:
  auto-configure-paper: true
  max-block-height: 320
  mining-check:
    enabled: true
    maximum-y: 64
    window-minutes: 10
    minimum-stone-blocks: 128
    minimum-valuable-veins: 5
    minimum-veins-per-stone: 0.025

combat:
  window-seconds: 3
  minimum-attacks: 12
  minimum-cps: 8.0
  maximum-aim-angle-degrees: 2.0
  minimum-accurate-ratio: 0.95
  flag-cooldown-seconds: 5
  kick-violation-level: 3

fly:
  hover-ticks: 12
  upward-ticks: 15
  maximum-hover-delta: 0.005
  minimum-upward-delta: 0.025
  flag-cooldown-seconds: 5
  kick-violation-level: 2
  bypass-permission-enabled: true

checks:
  flag-cooldown-seconds: 8
  kick-violation-level: 0
  timer:
    window-seconds: 2
    max-move-events: 50
  speed:
    window-seconds: 1.5
    max-blocks-per-second: 12.0
  strafe:
    max-air-blocks-per-second: 10.0
  no-slow:
    max-blocks-per-second: 8.0
  fast-break:
    window-seconds: 2
    max-events: 15
  fast-place:
    window-seconds: 2
    max-events: 24
  crystal-aura:
    window-seconds: 2
    max-events: 12
  auto-anchor:
    window-seconds: 2
    max-events: 8
  auto-totem:
    window-seconds: 30
    max-events: 3
  velocity:
    sample-delay-ticks: 4
    minimum-horizontal-speed: 0.18
    minimum-response-ratio: 0.35
  mace:
    minimum-smash-fall-distance: 1.5
    suspicious-base-damage: 18.0
  bow-damage:
    maximum-force: 0.3
    suspicious-base-damage: 12.0
  reach:
    max-distance: 3.4
  autoclicker:
    minimum-attacks: 16
    maximum-interval-variation: 0.02
  multi-target-aura:
    minimum-targets: 3
  scaffold:
    window-seconds: 3
    max-events: 4
  inventory-automation:
    window-seconds: 2
    max-events: 60
```

- Raise the minimum CPS or accurate-hit ratio to reduce alerts; lower them for a more sensitive detector.
- Increase `maximum-aim-angle-degrees` if latency or target movement makes the aim sample noisy; a larger value is more permissive.
- Set `kick-violation-level` to `0` to disable automatic kicks while retaining alerts and violation tracking.
- Increase `fly.hover-ticks` or `fly.upward-ticks` to make the flight check more tolerant; grant `serveranticheat.bypass.fly` only to trusted players.
- The `checks` group controls the additional rate heuristics. It is alert-only by default; set its `kick-violation-level` above `0` only after tuning on your server.
- Reload changes with `/sac reload`.

## Limitations

This is a best-effort collection of Paper-event heuristics, **not an exhaustive anti-cheat and not a packet-level replacement for a mature anti-cheat such as Grim**. Paper does not expose enough trustworthy client movement/packet data here to reliably detect no-fall when there is no server damage event, anti-hunger, no-push, malformed raw packets, exploit-specific inventory transaction manipulation, timer packet manipulation, every strafe/no-slow implementation, or all forms of aim assistance. Rate and damage anomalies do not identify the cheat that caused them. Paper Anti-Xray helps prevent common ore ESP, but it does not block every form of ESP or X-ray inference. The plugin cannot identify client software or guarantee protection from every cheat. Do not treat a single heuristic alert as proof; test thresholds with your server version, latency, plugins, and game modes before enabling kicks.

## Checks and local tests

The configured checks include melee aim/rate, flight, speed, airborne strafe, no-slow movement, timer-like movement update rate, reach, autoclicker timing, multi-target combat, scaffold-like placement, rapid breaking/placing, inventory click rate, crystal/anchor/totem rates, velocity response, mace damage, bow damage, and the custom Aegis Veil ore-mining-pattern signal. Each is a behavioral signal with known blind spots and false-positive risks.

Run the dependency-free math tests with:

```sh
./scripts/test-behavior-metrics.sh
```

Run the full build and CI verification with:

```sh
mvn verify
```
