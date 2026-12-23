import Toybox.Lang;
import Toybox.WatchUi;

// Hai trang của app: màn mũi tên (chính) và bản đồ (phụ). Mỗi trang giữ một bản, dùng chung một phiên.
module Pages {
    var _nav as GnavView?;
    var _map as MapPage?;

    function nav() as GnavView {
        var v = _nav;
        if (v == null) {
            v = new GnavView(new Session());
            _nav = v;
        }
        return v;
    }

    function map() as MapPage {
        var v = _map;
        if (v == null) {
            v = new MapPage(nav().session());
            _map = v;
        }
        return v;
    }

    function showNav() as Void {
        var v = nav();
        WatchUi.switchToView(v, new GnavDelegate(v), WatchUi.SLIDE_IMMEDIATE);
    }

    function showMap() as Void {
        var v = map();
        WatchUi.switchToView(v, new MapPageDelegate(v), WatchUi.SLIDE_IMMEDIATE);
    }
}
