# Security

## Reporting a problem

Found a way Nag Killer, its installers or its update check could be abused? Please don't open
a public issue. Report it privately here:

**[Report a vulnerability](https://github.com/jasoisjaso/byd-nag-killer/security/advisories/new)**

Say what you found, which version, and how to reproduce it. You'll get an answer within a week.
Once it's fixed and released, you're credited in the release notes unless you'd rather not be.

## What counts

* The app (`au.jaso.naglab`), for example another app on the car being able to make Nag Killer
  switch a safety system off.
* The background helper script and the install, update and remove scripts.
* The side camera tool the app runs as the car's shell user (`naglab_nkcam`), for example
  another app getting its pictures or putting its own on the dash.
* The update check and download.
* Anything sent off the car (see Privacy in the README).

## Versions

Only the latest release gets fixes. Update from About > Check for update.

## BYD's own software

Problems in the car's own system (DiLink, BYD apps, firmware) are BYD's to fix, not this
project's. Report those to BYD. If you're not sure which side a problem is on, use the private
report above and we'll work it out.
