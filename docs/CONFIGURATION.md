# Configuration

Pinota has four files and a folder in `plugins/Pinota`:

| File | What is in it |
| --- | --- |
| `config.yml` | when parties start, who can hit, votes and their rewards |
| `pinatas.yml` | the pinatas: looks, hits, tricks and rewards |
| `messages.yml` | every text, title and sound |
| `places.yml` | where pinatas appear. `/pinota place` writes it |
| `menus` | the [menu](#menus) of `/pinota menu`, and your own |

After a change, use `/pinota reload`. It lists every setting that is not there or makes no sense, in the chat and in the console. When a file cannot be read at all, it says in which line, and everything stays as it was. If `config.yml`, `pinatas.yml` or `places.yml` is broken when the server starts, votes still count, and their rewards wait until the file is fixed and read again. A setting that is not in a file has its default, so you can delete what you do not need.

Votes are in `votes.db`. Do not edit it while the server runs. A copy for each of the last 7 days is in `backups`, and `/pinota backup` makes one right away, of which the last 7 stay too. To go back to one, stop the server, delete `votes.db`, `votes.db-wal` and `votes.db-shm`, and put the copy there as `votes.db`.

## When a party starts

```yaml
party:
  votes: 20
  schedule: ["sat 18:00", "daily 20:30"]
  time-zone: Europe/Berlin
  min-players: 5
```

Votes, the clock and `/pinota start` all start parties. If one is on already, the next waits until it is over. With `min-players` a party waits until enough players are online. Parties that wait are still there after a restart, and one that a restart cuts off starts again.

A party of `/pinota start` does not wait for `min-players`.

## Where pinatas appear

Without any place they appear around the spot where the first world spawns. To choose, stand there and use one of these:

| Command | Where |
| --- | --- |
| `/pinota place add arena 0` | exactly here |
| `/pinota place add arena 20` | somewhere in 20 blocks around here |
| `/pinota place add hall box` | on the lowest ground between the corners of `/pinota place pos1` and `pos2` |
| `/pinota place add sky air` | between them at any height, and then it falls down |

Each party takes one of all places at random. To use only some, name them in `party.places`. `/pinota start llama arena` takes that place no matter what.

Pinota looks for solid ground close to the height of the place, so halls and caves work too. A region where mobs cannot spawn is fine.

## Pinatas

Only the mob is needed. Every other setting is explained in `pinatas.yml`.

```yaml
frog:
  mob: frog
  name: "<green><b>FROG"
  hits: 40
```

If there are several, each party picks one by its `weight`: one with 10 comes ten times as often as one with 1. With 0 it only comes when you name it in `/pinota start`.

On peaceful worlds the server takes monsters away, so a slime or a creeper needs another difficulty there.

A name can have `<phase>` in a gradient, which makes the colours flow: `<gradient:red:gold:red:<phase>>`.

### The text above it

`hologram` is the text above a pinata. It rides on it, so it follows every step without being sent again, and it is only updated when something in it changes.

```yaml
frog:
  mob: frog
  name: "<gradient:#66ff83:#52d3ff:#66ff83:<phase>><b>JUMPY FROG"
  size: 2.5
  hologram:
    lines:
      - "<name>"
      - "<bar:24:|>"
      - "<hotpink><top></hotpink> <gray>leads with <white><top-hits>"
      - "<gray><hits>/<max>  •  <time>"
    scale: 1.3
    background: black 45
    item: cake
```

![The frog with this text, and a cake above it](hologram.png)

A line can have colours like all other texts, and these:

| In a line | What it is |
| --- | --- |
| `<name>` | the name of the pinata, with its moving colours |
| `<hits>`, `<max>` | the hits that are left, and how many there were |
| `<bar>` | a bar of the hits that are left, from green to red |
| `<bar:30:█:gold:gray>` | the same with a length, a symbol, a colour, and a colour for what is gone. All of them are optional |
| `<time>` | how long it stays, such as 4:12. Without a time limit the line is left out |
| `<players>` | how many players have hit it |
| `<top>`, `<top-hits>` | who has the most hits. Until the first hit the line is left out |
| `%server_online%` | placeholders of PlaceholderAPI that are not about a player. They are updated every second |

| Setting | What it does | Default |
| --- | --- | --- |
| `height` | how far above its head it is, in blocks. A pinata of size 2 has twice as much | 0.5 |
| `scale` | 2 is twice as big | 1 |
| `background` | `none`, `default` for the one Minecraft has behind names, or a colour and how strong it is in percent, such as `black 40` | none |
| `shadow` | a shadow behind the letters | true |
| `see-through` | visible through walls | false |
| `bright` | bright in the dark too | true |
| `align` | `center`, `left` or `right` | center |
| `facing` | `center` turns to everyone who looks, `vertical` only turns sideways, `horizontal` only up and down, `fixed` never turns | center |
| `distance` | from how many blocks away it can be seen. The server has a limit too, `entity-tracking-range` in `spigot.yml` | 48 |
| `width` | lines longer than this many pixels are broken | 1000 |
| `item` | an item that spins above the text | none |

If you only want other lines, a list is enough: `hologram: ["<name>", "<bar>"]`. With `hologram: false` a pinata only has its name.

### Tricks

A trick is a chance in percent, or a section with more:

```yaml
tricks:
  teleport: 8
  knockback: { chance: 10, radius: 6, strength: 1.5, sound: entity.zombie.attack_wooden_door 0.6 1.4 }
```

| Trick | What it does | `radius` | `strength` | `seconds` |
| --- | --- | --- | --- | --- |
| `teleport` | it is somewhere else | how far (10) | | |
| `knockback` | throws players back | who is close enough (6) | how hard (1.1) | |
| `jump` | jumps up | | how high (1.1) | |
| `shrink` | is tiny for a moment | | | how long (5) |
| `speed` | makes players faster, in water too | who is close enough (12) | level of the effect (3) | how long (4) |

There is at most one after each hit.

## Rewards

A line is an item or a command of the console, with an optional chance in front. Every line is rolled by itself.

```yaml
rewards:
  - "diamond 3"
  - "25% golden_apple"
  - "0.5% /lp user <player> parent addtemp vip 1d"
  - "diamond_sword[enchantments={sharpness:5}]"
```

You do not have to write items by hand: hold one with everything on it and use `/pinota reward vote 25`, or `/pinota reward llama hit 25` for a pinata.

If a reward needs more, write it as a map:

```yaml
rewards:
  - { chance: 10, one-of: ["emerald 2", "golden_apple"], stop: true }
  - { give: ["diamond 2", "/say <player> is a VIP"], permission: my.vip }
  - { give: "gold_ingot 4", site: PlanetMinecraft }
```

| Setting | What it does |
| --- | --- |
| `give` | an item or command, or a list. All of them are given |
| `one-of` | a list from which one is given, instead of `give` |
| `chance` | in percent. Without it, always |
| `permission` | only for players who have it |
| `site` | only for votes of this site, or of a list of sites. The name is the one the site sends |
| `stop: true` | if it is won, the rewards after it are not rolled |
| `skip-offline: true` | not for votes of players who were away |
| `skip-vanished: true` | not for vanished players |

Commands can have `<player>`, and:

| Rewards | Also |
| --- | --- |
| votes and milestones | `<votes>` is the player's votes in all, `<site>` where they voted |
| `hit` | `<hits>` is how often they hit it so far, `<pinata>` |
| `last-hit`, `everyone`, `top` | `<hits>`, `<rank>` and `<pinata>` |
| `once` | `<player>` is who broke it, `<pinata>` |

`%player%` and placeholders of PlaceholderAPI work too. If an inventory is full, items fall on the ground, and only their owner can pick them up. Many commands at once are spread over a few ticks.

## Votes

Votes come from any plugin with the event of Votifier, such as NuVotifier. Without one, or with `listen: false`, `/pinota vote <player>` in the console counts one.

Players who are away get their rewards when they come back. `/pinota waiting <player>` shows how many votes wait. They are only paid once it is saved that they no longer wait, so nobody gets them twice.

Votes of the month start at zero in every new month. `/pinota month set`, `add` and `reset` change them.

Sites only send names, so votes belong to a name. Someone who changes theirs starts at zero.

Some sites send the same vote twice. If the time the site wrote on it is the same, the second one does not count.

### Links and reminders

```yaml
votes:
  links: ["https://example.com/vote", "https://example.org/server/1"]
  remind-every: 30
  remind-after: 24
```

`links` are the sites to vote on. `/pinota links` and the menu show them, and a click opens one.

With `remind-every: 30`, all players who have not voted in the last 24 hours (`remind-after`) read every 30 minutes that they can vote, with the links below it. The text is `vote.reminder` in `messages.yml`. A rank with the permission `pinota.remind` set to `false` is left alone.

## Hits

Hits by hand, with arrows and with everything that can be thrown count, but none by hand through a wall. With `hit.items`, a thrown item counts as itself, so add `snowball` if snowballs are fine.

## Texts

Everything in `messages.yml` can have colours in [MiniMessage](https://docs.papermc.io/adventure/minimessage/format), `&` codes, hex codes and the colour names of HTML. A text is a line for the chat, or a section with any of these:

```yaml
vote:
  thanks:
    chat: "Thank you!"
    title: "<gold>Thanks!"
    subtitle: "for your vote"
    actionbar: "<green>+1"
    sound: entity.player.levelup 0.8 1.25    # volume and pitch are optional
```

Leave a text empty to turn it off.

## Menus

Every file in `plugins/Pinota/menus` is a menu. `pinota.yml` opens with `/pinota menu`. Add as many as you like: `top.yml` is an example, and opens with `[menu] top` on an item.

They are written like the menus of DeluxeMenus, so most items can be copied over.

```yaml
menu_title: "<gradient:hotpink:gold>Parties"
size: 27          # 9, 18, 27, 36, 45 or 54

items:
  party:
    material: firework_rocket
    slot: 13
    display_name: "&6Next party"
    lore: ["&7{party_votes} of {party_goal} votes"]
  # two looks of one item: the first one that a player can see is shown
  chest: { material: chest, slot: 15, display_name: "&aVIP chest", click_commands: "[player] kit vip", view_requirement: { requirements: { vip: { type: has permission, permission: my.vip } } } }
  locked: { material: gray_dye, slot: 15, display_name: "&cVIP chest", lore: ["&7Locked"] }
  filler: { material: black_stained_glass_pane, slots: 0-26, display_name: " " }   # the last one
```

If two items want the same slot, the one higher up in the file gets it, so an item that fills the menu has to stay at the end. `/pinota reload` names items that never show because of another one.

A slot is a number, counted from 0 at the top left. Write one (`13`), some of them (`0-8`) or a list (`["10-16", "19-25", 31]`). An open menu follows what changes, such as votes, a permission or a placeholder, once a second.

### Top voters and pages

`voters` fills its `slots` with those who have the most votes this month, up to 100 of them:

```yaml
voters:
  slots: ["10-16", "19-25"]
  material: head-{voter}
  display_name: "&6{rank}. &f{voter}"
  lore: ["&7Votes: &f{voter_votes}"]
```

When all the slots are full, the menu gets another page by itself, so it needs an item with `[next]` and one with `[previous]`. They only show when there is a page to go to. An item with a `page` makes more pages too.

### Items

| Setting | What it does |
| --- | --- |
| `material` | An item, `head-<player>`, or `basehead-<texture>` for a head from a website |
| `slot`, `slots` | Where it is |
| `page` | Only on this page. Without this, on all of them |
| `priority` | If several items want a slot, the one with the lowest number that can be seen gets it. Those without a number come last, in the order of the file. The `voters` come before all of them |
| `display_name`, `lore`, `amount`, `glow` | How it looks |
| `model_data`, `item_model` | For resource packs |
| `view_requirement` | Who can see it |
| `click_requirement` | Who can click it, with `deny_commands` for the others |
| `click_commands` | What every click does. Also `left_`, `right_`, `shift_left_`, `shift_right_` and `middle_click_commands` |

### Clicks

| Click | What it does |
| --- | --- |
| `[player] <command>`, `[console] <command>` | Runs a command as the player or the console |
| `[message] <text>`, `[broadcast] <text>` | Writes to the player or to everyone |
| `[sound] <sound> <volume> <pitch>` | Such as `ui.button.click 0.5 1` |
| `[menu] <menu>`, `[close]` | Opens another menu, or closes this one |
| `[next]`, `[previous]` | Goes to another page |

The next click counts when the commands of the last one have run, so something for one use cannot be taken twice. That does not cover a `[console]` command that finishes its work later, for example after asking a database.

In commands, do not use placeholders that players can choose, such as a nickname. One with spaces in it changes the command. `{player}` is safe.

### Requirements

```yaml
view_requirement:
  requirements:
    rank: { type: has permission, permission: group.vip }
    level: { type: ">=", input: "%player_level%", output: "10" }
```

All of them have to be met. The types are `has permission`, `string equals`, `string equals ignorecase`, `string contains`, `==`, `!=`, `>`, `>=`, `<` and `<=`. With a `!` in front, the ones in words are the other way around.

### Values

Everything in the table of [placeholders](#placeholders), without `pinota_`: `{votes_month}`, `{party_next}`, `{top_1_name}` and so on. They work without PlaceholderAPI. There are also `{player}`, `{page}` and `{pages}`, and `{rank}`, `{voter}` and `{voter_votes}` in `voters`. Placeholders of other plugins need PlaceholderAPI.

## Hiding other players

A crowd around a pinata is hard work for some computers. With `/pinatavisibility hide` a player does not see the others while there is a party in their world, and Minecraft also takes them out of their player list for that time. The choice is remembered. `show`, `toggle` and `status` are there too, and `/pinota visibility` is the same.

Whom another plugin hides, such as vanished staff, stays hidden.

## Commands

| Command | What it does | Permission |
| --- | --- | --- |
| `/pinota` | what is going on, how far the next party is, your votes | `pinota.use` (everyone) |
| `/pinota menu` | votes and parties in a [menu](#menus) | `pinota.use` |
| `/pinota links` | where to vote | `pinota.use` |
| `/pinota votes [player]`, `/pinota top` | votes of someone, and the most of this month | `pinota.use` |
| `/pinatavisibility [hide\|show\|toggle\|status]` | hide other players during parties | `pinota.visibility` (everyone) |
| `/pinota go` | teleport to the pinata | `pinota.go` (operators) |
| `/pinota start [pinata] [place]` | start a party | `pinota.admin` (operators) |
| `/pinota stop` | end it, and take away those that wait | `pinota.admin` |
| `/pinota place add\|remove\|list\|pos1\|pos2` | see [above](#where-pinatas-appear) | `pinota.admin` |
| `/pinota reward vote [chance]` | add the item in your hand to the rewards for votes | `pinota.admin` |
| `/pinota reward <pinata> <list> [chance]` | or to `hit`, `last-hit`, `everyone` or `top.1` of a pinata | `pinota.admin` |
| `/pinota vote <player> [count] [site]` | count votes, for example as a test | `pinota.admin` |
| `/pinota setvotes <count>` | the votes for the next party | `pinota.admin` |
| `/pinota month set\|add <player> <count>` | change votes of this month | `pinota.admin` |
| `/pinota month reset <player\|everyone>` | start the month again | `pinota.admin` |
| `/pinota waiting <player> [clear]` | votes that wait for someone who is away | `pinota.admin` |
| `/pinota backup` | copy `votes.db` | `pinota.admin` |
| `/pinota reload` | read the files again | `pinota.admin` |

`/pinata` is the same as `/pinota`. Hitting a pinata needs `pinota.hit`, which everyone has.

## Placeholders

With PlaceholderAPI:

| Placeholder | What it is |
| --- | --- |
| `%pinota_votes%` | the player's votes in all |
| `%pinota_votes_month%` | their votes this month |
| `%pinota_votes_month_left_10%` | how many are missing to 10 this month |
| `%pinota_votes_waiting%` | votes whose rewards wait for them |
| `%pinota_visibility%` | `hidden` or `visible` |
| `%pinota_party_votes%`, `%pinota_party_goal%`, `%pinota_party_left%` | votes for the next party, how many it takes, and how many are missing |
| `%pinota_party_on%` | `true` while there is a party |
| `%pinota_party_next%` | time until the next party of the schedule |
| `%pinota_top_1_name%`, `%pinota_top_1_votes%` | the most votes this month, up to number 99 |
| `%pinota_vote_links%` | how many sites there are to vote on |
