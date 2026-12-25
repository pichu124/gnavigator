import Toybox.Lang;
import Toybox.WatchUi;

// Xuống: bản đồ chạy theo xe. Chỉ ở chế độ mẫu: Lên sang bước sau, Start tạm dừng/chạy tiếp.
class GnavDelegate extends WatchUi.BehaviorDelegate {
    private var _view as GnavView;

    function initialize(view as GnavView) {
        BehaviorDelegate.initialize();
        _view = view;
    }

    function onNextPage() as Boolean {
        Pages.showLive();
        return true;
    }

    function onPreviousPage() as Boolean {
        _view.nextWithVibration();
        return true;
    }

    function onSelect() as Boolean {
        _view.togglePause();
        return true;
    }
}
