import Toybox.Lang;

// Dữ liệu mẫu cho màn dẫn đường (bài thử 4): mỗi kiểu mũi tên một bước, tên đường công khai ở Hà Nội.
// Cùng dạng thông điệp `g` mà điện thoại sẽ gửi.
module DemoData {
    function steps() as Array<Dictionary> {
        return [
            {"m" => "R", "d" => 350, "n" => "Nguyễn Thị Minh Khai", "e" => 460, "rm" => 4200, "lim" => 50, "c" => 1, "o" => false, "cam" => -1, "cu" => -1},
            {"m" => "L", "d" => 600, "n" => "Đại lộ Thăng Long", "e" => 462, "rm" => 3800, "lim" => 80, "c" => 2, "o" => false, "cam" => 250, "cu" => -1},
            {"m" => "U", "d" => 2900, "n" => "Vành đai 2 / Đường Láng", "e" => 465, "rm" => 3700, "lim" => 60, "c" => 2, "o" => true, "cam" => -1, "cu" => -1},
            {"m" => "O", "d" => 170, "n" => "Phạm Văn Đồng", "e" => 466, "rm" => 6300, "lim" => 60, "c" => 1, "o" => false, "cam" => -1, "cu" => -1},
            {"m" => "M", "d" => 120, "n" => "Vành đai 2", "e" => 466, "rm" => 4000, "lim" => 60, "c" => 2, "o" => false, "cam" => -1, "cu" => -1},
            {"m" => "C", "d" => 250, "n" => "Hồ Tùng Mậu", "e" => 466, "rm" => 4000, "lim" => 50, "c" => 1, "o" => false, "cam" => 400, "cu" => -1},
            {"m" => "S", "d" => 800, "n" => "Phố Phùng Chí Kiên", "e" => 461, "rm" => 3900, "lim" => 40, "c" => 2, "o" => false, "cam" => -1, "cu" => 400},
            {"m" => "D", "d" => 900, "n" => "Bệnh viện Bạch Mai / Giải Phóng, Phương Mai", "e" => 460, "rm" => 900, "lim" => 50, "c" => 1, "o" => false, "cam" => -1, "cu" => -1},
            {"m" => "?", "d" => 60, "n" => "Ngõ 106 Hoàng Quốc Việt", "e" => 455, "rm" => 1500, "lim" => 0, "c" => 0, "o" => false, "cam" => -1, "cu" => -1}
        ] as Array<Dictionary>;
    }
}
