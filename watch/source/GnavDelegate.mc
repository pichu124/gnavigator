import Toybox.Lang;
import Toybox.WatchUi;

// Xuống: bản đồ chạy theo xe. Back giữa chuyến phải bấm hai lần mới thoát. Chưa nối được điện thoại thì Lên hoặc Start
// mở dữ liệu mẫu; đang xem mẫu: Lên sang bước sau, Start tạm dừng/chạy tiếp.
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

    function onBack() as Boolean {
        return !_view.mayLeave();
    }
}
