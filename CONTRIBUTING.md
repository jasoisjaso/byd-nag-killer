# Contributing

Thanks for wanting to help. Most of what's in the app came from owners reporting what their car
does, so you don't need to write code to be useful.

## Without code

* **Bugs:** open a [bug report](https://github.com/jasoisjaso/byd-nag-killer/issues/new?template=bug.yml).
  The car report (About > Car report) answers most questions before they're asked.
* **Another car or country:** install it, make a car report and post it with a
  [car report issue](https://github.com/jasoisjaso/byd-nag-killer/issues/new?template=car.yml),
  even if everything works. That's how the Compatibility table gets filled in.
* **Ideas:** open a [feature request](https://github.com/jasoisjaso/byd-nag-killer/issues/new?template=feature.yml).
  Say what annoys you about the car, not only the fix you have in mind.

Search the issues first. If yours is already there, add your car and software version to it
rather than opening a new one.

## With code

Building and testing are in [DEVELOPERS.md](DEVELOPERS.md). Short version: JDK 17+, no Gradle,
`tools/get-tools.sh` once, then `app/test/run.sh`. If you touch a screen, also run
`app/test/screens.sh`.

Before a pull request:

* **Open an issue first** for anything bigger than a small fix, so we can agree on it before
  you put the work in.
* **One thing per pull request.** Three features in one PR is hard to review and hard to test
  on a car.
* **Say what you tested on a real car**, which car, which software version. "Builds and tests
  pass, not tried on a car" is fine, just say so.
* **Tests pass** (`app/test/run.sh`), and new logic gets a test.
* **Plain words in the app.** People read it while parked in a car, so keep it short and skip
  the jargon.

## Rules for anything that writes to the car

These aren't negotiable, because a mistake here happens in a moving car:

* Read back every write. The car doesn't say whether it took a change.
* Anything that moves the car's hardware (seats, mirrors, drive mode) only in Park.
* Safety systems are never switched off unless the driver turned that on and confirmed it.
* Look up command numbers by name through `Codes` / `DexConsts`. BYD moves them between
  firmware versions.
* No resets, coding, ECU or firmware writes, clearing fault codes, or anything needing root.
  If you're not sure whether a call is safe, ask in the issue first.

## Licence

By sending a pull request you agree your code is released under the project's
[MIT licence](LICENSE).
