title: Typegrain installs as com.typegrain.keyboard, signed with its own key
issue: 454
events: settings_about
---
The app's installed id is now com.typegrain.keyboard, the id it will keep on Google Play, so Android sees it as a new app.
GitHub releases and the Play build are signed with one new key of our own, so either one updates the other.
An install of the old id stays as it is until the move of #456.

Test:
- Install a dev or release build of this version: it shows up next to the old Typegrain, not over it.
- Turn the new Typegrain on in the system keyboard settings and type: everything works as in the old one.

Watch for:
- The old app updated or replaced by this build.
