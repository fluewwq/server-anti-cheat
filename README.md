# Server Anti-Cheat

A lightweight Paper anti-cheat plugin with configurable combat and flight heuristics, staff alerts, moderation commands, and setup guidance for Paper's built-in anti-xray.

## Compatibility

- **Server:** Paper 1.21.11 or newer, Java 21 or newer.
- **Clients:** Clients supported by the server. To let older Minecraft clients connect to a newer server, install a compatible ViaVersion setup; this plugin does not translate protocols itself.
- This is not a universal plugin for every Minecraft server implementation or every historical server release. It targets the Paper API for 1.21.11+.

## Build and install

Build the plugin with Maven:

```sh
mvn package
```

Copy `target/server-anti-cheat-1.0.0.jar` to the server's `plugins/` directory, then restart Paper. The plugin creates `plugins/ServerAntiCheat/config.yml` on first startup.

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
| `/sac reload` | Reload `config.yml` | `serveranticheat.admin` |

The command has the alias `/serveranticheat`. Operators receive the admin and alert permissions by default.

## X-ray protection

Block ESP that relies on seeing hidden ores is countered by Paper's server-side anti-xray obfuscation: it substitutes configured hidden blocks in data sent to clients, so the client does not receive those ore locations to render. This is prevention, not reliable identification of a particular ESP mod. In `config/paper-world-defaults.yml` (or the relevant per-world `paper-world.yml`), configure the `world-settings.default.anti-xray` section. For example:

```yaml
world-settings:
  default:
    anti-xray:
      enabled: true
      engine-mode: 2
      max-block-height: 64
      update-radius: 2
      lava-obscures: false
      use-permission: false
      hidden-blocks:
        - diamond_ore
        - deepslate_diamond_ore
        - emerald_ore
        - deepslate_emerald_ore
        - gold_ore
        - deepslate_gold_ore
        - iron_ore
        - deepslate_iron_ore
        - copper_ore
        - deepslate_copper_ore
        - coal_ore
        - deepslate_coal_ore
        - lapis_ore
        - deepslate_lapis_ore
        - redstone_ore
        - deepslate_redstone_ore
        - ancient_debris
        - nether_gold_ore
        - nether_quartz_ore
      replacement-blocks:
        - stone
        - deepslate
        - netherrack
```

Merge the settings into Paper's generated file rather than replacing it. Adjust `max-block-height` for your world and confirm block names against the [Paper Anti-Xray documentation](https://docs.papermc.io/paper/anti-xray/) when updating Paper. Restart the server after changing world settings. The plugin does not modify Paper's world files.

## Configuration

`plugins/ServerAntiCheat/config.yml`:

```yaml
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

This is a best-effort collection of Paper-event heuristics, **not an exhaustive anti-cheat and not a packet-level replacement for a mature anti-cheat such as Grim**. Paper does not expose enough trustworthy client movement/packet data here to reliably detect no-fall, anti-hunger, no-push, timer packet manipulation, every strafe/no-slow implementation, inventory automation, or all forms of aim assistance. Rate and damage anomalies do not identify the cheat that caused them. Block ESP protection comes from Paper Anti-Xray configuration, not this plugin. The plugin cannot identify client software or guarantee detection. Do not treat a single heuristic alert as proof; test thresholds with your server version, latency, plugins, and game modes before enabling kicks.

## Checks and local tests

The configured checks include melee aim/rate, flight, speed, airborne strafe, no-slow movement, timer-like movement update rate, reach, autoclicker timing, multi-target combat, scaffold-like placement, rapid breaking/placing, inventory click rate, crystal/anchor/totem rates, velocity response, mace damage, and bow damage. Each is a behavioral signal with known blind spots and false-positive risks.

Run the dependency-free math tests with:

```sh
./scripts/test-behavior-metrics.sh
```

Run the full build and CI verification with:

```sh
mvn verify
```
