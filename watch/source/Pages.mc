import Toybox.Lang;
import Toybox.WatchUi;

// Ba trang của app, bấm Xuống để sang trang sau: màn mũi tên, bản đồ chạy theo xe, bản đồ Garmin.
// Mỗi trang giữ một bản, dùng chung một phiên.
module Pages {
    var _nav as GnavView?;
    var _live as LiveMap?;
    var _garmin as MapPage?;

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

    function garmin() as MapPage {
        var v = _garmin;
        if (v == null) {
            v = new MapPage(nav().session());
            _garmin = v;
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

    function showGarmin() as Void {
        var v = garmin();
        WatchUi.switchToView(v, new MapPageDelegate(v), WatchUi.SLIDE_IMMEDIATE);
    }
}
