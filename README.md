# Pinota

[![Build](https://github.com/GroovyyTheDev/Pinota/actions/workflows/build.yml/badge.svg)](https://github.com/GroovyyTheDev/Pinota/actions/workflows/build.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

Pinata parties for Paper and Folia, started by votes, by the clock or by you.

A pinata appears, everyone hits it, sweets fly out, and it runs, kicks and jumps until it breaks. Then everyone who helped gets a reward, and those with the most hits get more.

![Three players hit a pinata with a hologram above it, and sweets fly out](docs/party.png)

- Put the jar in `plugins` and use `/pinota start`. Votes count as soon as a vote plugin such as NuVotifier is there.
- A reward is one line: `"25% diamond 3"`. Or hold an item and use `/pinota reward`.
- Any mob can be a pinata, with its own size, colours, tricks and rewards, and a hologram above it with the hits left, the time and who leads.
- Votes of players who are away wait for them, and a party that a crash cuts off starts again.
- `/pinota menu` shows votes, top voters and the next party. Every [item of it](docs/CONFIGURATION.md#menus) can be changed, as in DeluxeMenus.
- Players with slow computers can hide the crowd with `/pinatavisibility`.

## Install

1. Download `Pinota-<version>.jar` from the [releases](https://github.com/GroovyyTheDev/Pinota/releases) and put it in `plugins`.
2. Restart the server.
3. Stand where pinatas should appear and use `/pinota place add arena 10`. Without a place they appear where the world spawns.

One jar for Paper, Purpur and Folia, from 1.21.4 to the newest 26.x. Needs Java 21 or newer. Tested with players on Paper 1.21.4, 1.21.11 and 26.3 and on Folia 1.21.11 and 26.3. NuVotifier and PlaceholderAPI are used when they are installed.

## Commands

| Command | What it does | Permission |
| --- | --- | --- |
| `/pinota` | What is going on, and how far the next party is | `pinota.use` (everyone) |
| `/pinota menu` | Votes, top voters and the next party in a menu | `pinota.use` |
| `/pinota links` | Where to vote | `pinota.use` |
| `/pinota votes [player]`, `/pinota top` | Who voted how often | `pinota.use` |
| `/pinatavisibility [hide\|show\|toggle\|status]` | Hide other players during parties | `pinota.visibility` (everyone) |
| `/pinota go` | Teleport to the pinata | `pinota.go` (operators) |
| `/pinota start [pinata] [place]`, `/pinota stop` | Start or end a party | `pinota.admin` (operators) |
| `/pinota place add <name> [radius]` | Let pinatas appear where you stand | `pinota.admin` |
| `/pinota reward <pinata> hit 25` | Add the item in your hand as a reward | `pinota.admin` |
| `/pinota reload` | Read the files again, and see what is wrong in them | `pinota.admin` |

`/pinata` works too. There are [more for votes and places](docs/CONFIGURATION.md#commands).

## Configure

```yaml
# pinatas.yml
frog:
  mob: frog
  name: "<green><b>FROG"
  size: 2
  hits: 40
  tricks: { teleport: 10, jump: 20 }
  rewards:
    hit: ["30% slime_ball"]
    everyone: ["diamond 2", "10% /eco give <player> 500"]
    top:
      1: ["diamond_block"]
```

See [Configuration](docs/CONFIGURATION.md) for everything: schedules, places, menus, reminders to vote, tricks, rewards with conditions, texts and placeholders.

**PlaceholderAPI:** `%pinota_votes%`, `%pinota_party_left%`, `%pinota_top_1_name%` and [more](docs/CONFIGURATION.md#placeholders).

## Performance

| 40 players online | No party | A pinata is out | Everyone hits it |
| --- | --- | --- | --- |
| Time for a tick | 1.9 ms | 2.1 ms | 3.2 ms |
| Sent to each player | 0.2 KB/s | 1.1 KB/s | 4.8 KB/s |

A server has 50 ms for each tick. By itself, a hit takes about 0.02 ms and a vote 0.02 to 0.03 ms, with rewards, texts and everything else. Votes are saved on a thread of their own, so the disk never holds up a tick. The hologram rides on the pinata, so moving it sends nothing. However many players hit at once, the bar and the hologram change at most four times a second and the text of the bar twice, a hit makes a sound at most ten times a second, and no more than 15 sweets fly around until it breaks.

If your players have slow connections, `animation: 0` in `config.yml` stops the moving colours, which are most of what is sent while nobody hits it.

<sub>On Paper 1.21.11 with a 1.5 GB heap, on a cloud server with 4 cores that ran the players too: the average tick of 8 seconds, as the median of three runs with two parties each, with 40 players who stand around the pinata, hit it 1.7 times a second and view 3 chunks. Hits and votes are medians of 2000, measured with 1.0.0. Run it yourself: build `bench` with `./gradlew :bench:jar`, put it next to Pinota and use `/pinotabench`.</sub>

## Statistics

Every 30 minutes Pinota sends its version and those of Minecraft and Java, the server software, how many players are online, whether there is a vote plugin, PlaceholderAPI, a schedule, places and pinatas of your own, and a random-looking number that tells servers apart. No names of players or worlds, and the address of the server is not stored. It shows how many servers use Pinota and what is worth working on. `stats: false` in `config.yml` turns it off, and so does turning off bStats for the whole server.

Where to send it is in [`docs/stats-address.txt`](docs/stats-address.txt), which Pinota reads once a day. While that file is empty, nothing is sent.

## For developers

```
./gradlew build        # the jar is in build/libs
./gradlew runServer    # a test server with Pinota on it
```

Found a bug? Open an [issue](https://github.com/GroovyyTheDev/Pinota/issues) with your `config.yml` and `pinatas.yml`. Pull requests are welcome; `./gradlew build` has to pass.

## License

[MIT](LICENSE)
