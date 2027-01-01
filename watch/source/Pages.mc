import Toybox.Lang;
import Toybox.WatchUi;

// Hai trang của app, bấm Xuống để đổi: màn mũi tên, bản đồ chạy theo xe. Giữ Lên ở trang bản đồ: trang đo.
// Mỗi trang giữ một bản, dùng chung một phiên.
module Pages {
    var _nav as GnavView?;
    var _live as LiveMap?;

    function nav() as GnavView {
        var v = _nav;
        if (v == null) {
            v = new GnavView(new Session());
            _nav = v;
        }
        return v;
    }

    function live() as LiveMap {
        var v = _live;
        if (v == null) {
            v = new LiveMap(nav().session());
            _live = v;
        }
        return v;
    }

    function showNav() as Void {
        var v = nav();
        WatchUi.switchToView(v, new GnavDelegate(v), WatchUi.SLIDE_IMMEDIATE);
    }

    function showLive() as Void {
        var v = live();
        WatchUi.switchToView(v, new LiveMapDelegate(v), WatchUi.SLIDE_IMMEDIATE);
    }

    function showMeasure() as Void {
        var v = new MeasureView(live(), nav().session());
        WatchUi.switchToView(v, new MeasureDelegate(v), WatchUi.SLIDE_IMMEDIATE);
    }
}
