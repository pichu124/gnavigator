import Toybox.Application;
import Toybox.Lang;
import Toybox.WatchUi;

// App đồng hồ gnavigator: màn mũi tên và hai trang bản đồ, dữ liệu từ app điện thoại.
// Khi chưa có thông điệp nào thì chạy dữ liệu mẫu.
class GnavApp extends Application.AppBase {
    function initialize() {
        AppBase.initialize();
    }

    function getInitialView() as [WatchUi.Views] or [WatchUi.Views, WatchUi.InputDelegates] {
        var view = Pages.nav();
        return [view, new GnavDelegate(view)];
    }
}
