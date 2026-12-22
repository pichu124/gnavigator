import Toybox.Lang;
import Toybox.WatchUi;

// Nút cho chế độ mẫu: lên/xuống đổi bước, Start tạm dừng/chạy tiếp.
class GnavDelegate extends WatchUi.BehaviorDelegate {
    private var _view as GnavView;

    function initialize(view as GnavView) {
        BehaviorDelegate.initialize();
        _view = view;
    }

    function onNextPage() as Boolean {
        _view.next();
        return true;
    }

    function onPreviousPage() as Boolean {
        _view.previous();
        return true;
    }

    function onSelect() as Boolean {
        _view.togglePause();
        return true;
    }
}
