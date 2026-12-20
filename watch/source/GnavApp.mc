import Toybox.Application;
import Toybox.Lang;
import Toybox.WatchUi;

// Khung tối thiểu để CI dựng .prg; app thật bắt đầu sau cổng quyết định.
class GnavApp extends Application.AppBase {
    function initialize() {
        AppBase.initialize();
    }

    function getInitialView() as [WatchUi.Views] or [WatchUi.Views, WatchUi.InputDelegates] {
        return [new GnavView()];
    }
}
