# Google Play refuses an app that installs its own updates. The build stops here if any code can still reach the updater.
-checkdiscard class app.zakhm.UpdateJob
-checkdiscard class app.zakhm.InstallResultActivity
-checkdiscard class app.zakhm.InstallReceiver
