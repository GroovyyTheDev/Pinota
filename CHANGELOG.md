# Changelog

## 1.2.0

- `/pinota menu` shows the votes, the next party and the top voters in a menu, and admins can start a party there. Every item can be changed in the new folder `menus`, which also takes menus of your own
- `/pinota links` shows where to vote. The sites go in `votes.links` in `config.yml`
- `remind-every` in `config.yml` reminds players who have not voted. It is off until you set it
- `%pinota_top_1_name%` goes up to number 99, and `%pinota_vote_links%` is new
- `/pinota reload` lists every mistake in the files in the chat, with the line if a file cannot be read. It also names places that are not there
- The text of the bar is sent at most twice a second, and the particles around a pinata half as often. The length of the bar still follows every hit

## 1.1.0

Rewards
- A milestone could be paid twice, or not at all, if a vote came in just after joining or with `max-waiting`
- Votes that waited could be paid again after each restart while `votes.db` could not be written
- Rewards that fall on the ground are safe from hoppers and mobs, and nobody loses one by leaving in the same moment
- Rewards that waited were not paid to players who joined on the death screen
- Many commands of rewards are spread over a few ticks

Files
- Typos, settings that are not there and values that make no sense are named, with the file they are in
- A list with one entry can be written without the list
- A broken file at the start no longer loses votes. They count, and their rewards wait until it is fixed
- `/pinota reward` and `/pinota place` leave comments and everything else in a file alone
- `/pinota reward` replaced a pinata with capitals in its name
- A full disk no longer leaves an empty file, and votes are saved again as soon as there is space
- Copies made with `/pinota backup` no longer push out the daily ones, and an old one that cannot be deleted no longer stops new ones

Parties
- Pinatas cannot be taken away in boats or through portals, and lightning does not end a party with a pig
- Hits by hand do not count through walls, and a thrown item counts as itself for `hit.items`
- Hits of players with Weakness count
- In a tall box, pinatas appear on the ground and not on the roof
- Hits send less and at most 15 sweets fly around instead of 30, a rainbow carpet makes no sound, and hiding players is spread over a second
- Players who left during a countdown stayed in memory

Commands
- `/pinota place delete` moved a place. Now it removes it, and words and numbers that make no sense change nothing
- `/pinota stop` and `/pinota votes` say so when there is no party or no such voter
- Texts that work for any number

New
- [Statistics](README.md#statistics) for the website. `stats: false` turns them off

## 1.0.0

The first public release.

- Pinata parties that start with votes, by the clock or with `/pinota start`
- Any mob as a pinata, with its own size, colours, hits, tricks and rewards
- A hologram above it with any lines you like, such as the hits left, a bar, the time and who leads
- Rewards for votes, hits, the last hit, everyone who helped and the most hits, one line for each
- Hold an item and use `/pinota reward` to add it
- Milestones, votes of the month and the most votes
- Votes of players who are away wait until they come back
- Places on a spot, in a radius or between two corners
- `/pinatavisibility` hides other players during a party
- Titles, sounds, action bars and MiniMessage, `&` codes, hex codes and HTML colour names in every text
- PlaceholderAPI and Folia support
