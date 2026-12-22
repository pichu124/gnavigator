import Toybox.Application;
import Toybox.Lang;
import Toybox.WatchUi;

// App đồng hồ gnavigator. Hiện chạy màn dẫn đường mẫu với dữ liệu giả (bài thử 4).
class GnavApp extends Application.AppBase {
    function initialize() {
        AppBase.initialize();
    }

    function getInitialView() as [WatchUi.Views] or [WatchUi.Views, WatchUi.InputDelegates] {
        var view = new GnavView();
        return [view, new GnavDelegate(view)];
    }
}
