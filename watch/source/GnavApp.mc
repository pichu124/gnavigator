import Toybox.Application;
import Toybox.Lang;
import Toybox.WatchUi;

// App đồng hồ gnavigator: màn mũi tên và hai trang bản đồ, dữ liệu từ app điện thoại.
class GnavApp extends Application.AppBase {
    function initialize() {
        AppBase.initialize();
    }

    function getInitialView() as [WatchUi.Views] or [WatchUi.Views, WatchUi.InputDelegates] {
        var view = Pages.nav();
        return [view, new GnavDelegate(view)];
    }

    function onStop(state as Dictionary?) as Void {
        Pages.nav().session().sayBye();
    }

    // Màn vừa sáng lại: vẽ ngay, đừng để thấy hình cũ.
    function onDisplayModeChanged() as Void {
        if (Screen.on()) {
            WatchUi.requestUpdate();
        }
    }
}
