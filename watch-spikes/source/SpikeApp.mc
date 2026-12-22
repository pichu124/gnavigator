import Toybox.Application;
import Toybox.Lang;
import Toybox.WatchUi;

// App thử cho Giai đoạn 0 (bài thử 1, 2, 3). Code bỏ đi, không phải app thật.
// Nút Lên/Xuống: đổi trang. Nút Start: hành động của trang. Nút Back: thoát.
class SpikeApp extends Application.AppBase {
    function initialize() {
        AppBase.initialize();
    }

    function getInitialView() as [WatchUi.Views] or [WatchUi.Views, WatchUi.InputDelegates] {
        return [Pages.view(0), new PageDelegate(0)];
    }
}

module Pages {
    const COUNT = 3;
    // Giữ một bản mỗi trang để bộ đếm không mất khi đổi trang.
    var _views as Array<WatchUi.View or Null> = [null, null, null];

    function view(i as Number) as WatchUi.View {
        var v = _views[i];
        if (v == null) {
            if (i == 0) {
                v = new LinkView();
            } else if (i == 1) {
                v = new MapSpikeView();
            } else {
                v = new WakeView();
            }
            _views[i] = v;
        }
        return v;
    }
}

class PageDelegate extends WatchUi.BehaviorDelegate {
    private var _page as Number;

    function initialize(page as Number) {
        BehaviorDelegate.initialize();
        _page = page;
    }

    function onNextPage() as Boolean {
        return go((_page + 1) % Pages.COUNT, WatchUi.SLIDE_UP);
    }

    function onPreviousPage() as Boolean {
        return go((_page + Pages.COUNT - 1) % Pages.COUNT, WatchUi.SLIDE_DOWN);
    }

    function onSelect() as Boolean {
        var v = Pages.view(_page);
        if (v instanceof WakeView) {
            (v as WakeView).playNextVibe();
        } else if (v instanceof LinkView) {
            (v as LinkView).reset();
        } else if (v instanceof MapSpikeView) {
            (v as MapSpikeView).cycleMode();
        }
        return true;
    }

    // Giữ nút Lên: đổi chu kỳ đánh thức màn hình (trang 3).
    function onMenu() as Boolean {
        var v = Pages.view(_page);
        if (v instanceof WakeView) {
            (v as WakeView).cyclePeriod();
        }
        return true;
    }

    private function go(page as Number, transition as WatchUi.SlideType) as Boolean {
        WatchUi.switchToView(Pages.view(page), new PageDelegate(page), transition);
        return true;
    }
}
