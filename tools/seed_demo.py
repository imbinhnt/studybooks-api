#!/usr/bin/env python3
"""Dữ liệu DEMO cho StudyBooks — người dùng ảo, tin đăng và giao dịch tạo bằng
kịch bản hạt giống qua API thật. Đây không phải người dùng thật và không dùng
để trình bày như số liệu người dùng thật.

Chạy lặp lại được: tài khoản demo cố định theo email; nếu bộ dữ liệu đã có
(tài khoản demo chính đã có tin), kịch bản dừng và không nhân đôi.

Cách chạy:  python3 tools/seed_demo.py [http://localhost:8081]
Tài khoản quản trị demo được tạo như tài khoản thường; cấp quyền ADMIN bằng
một lệnh SQL trực tiếp (API công khai không tự cấp ADMIN):
  UPDATE users SET role='ADMIN' WHERE email='admin.demo@hcmue.edu.vn';
"""
import json
import sys
import urllib.error
import urllib.request

BASE = (sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8081") + "/api/v1"
PASSWORD = "demo-studybooks-2026"

# 18 sinh viên ảo, tên hư cấu, phân bổ nhiều khoa.
USERS = [
    ("minhanh.demo", "Nguyễn Minh Anh", "FIT"),
    ("quocbao.demo", "Trần Quốc Bảo", "FIT"),
    ("thuylinh.demo", "Phạm Thùy Linh", "FIT"),
    ("ducanh.demo", "Lê Đức Anh", "FIT"),
    ("khanhvy.demo", "Võ Khánh Vy", "TOAN"),
    ("hoangnam.demo", "Đặng Hoàng Nam", "TOAN"),
    ("thanhthao.demo", "Bùi Thanh Thảo", "VAN"),
    ("minhkhoi.demo", "Hồ Minh Khôi", "VAN"),
    ("phuongchi.demo", "Ngô Phương Chi", "ANH"),
    ("tuananh.demo", "Dương Tuấn Anh", "ANH"),
    ("ngocmai.demo", "Lý Ngọc Mai", "TLH"),
    ("vankhanh.demo", "Trịnh Văn Khánh", "KHGD"),
    ("thanhhuyen.demo", "Đỗ Thanh Huyền", "DIA"),
    ("quanghuy.demo", "Phan Quang Huy", "SU"),
    ("myduyen.demo", "Huỳnh Mỹ Duyên", "LY"),
    ("trongnghia.demo", "Cao Trọng Nghĩa", "HOA"),
    ("baotran.demo", "Tạ Bảo Trân", "SINH"),
    ("anhthu.demo", "Chu Anh Thư", "GDTH"),
]
MAIN_SELLER = "minhanh.demo"   # tài khoản demo chính phía bán
MAIN_BUYER = "quocbao.demo"    # tài khoản demo chính phía mua
ADMIN = ("admin.demo", "Quản trị viên demo")

GRADES = ["LIKE_NEW", "GOOD", "GOOD", "FAIR", "GOOD", "FAIR"]
NOTES = [
    "Sách học một kỳ, còn mới, không ghi chép vào trang. Gặp nhận ở thư viện cơ sở chính.",
    "Bản in rõ, bìa còn cứng, vài chỗ gạch chân bằng bút chì nhẹ. Ưu tiên bạn học cùng môn kỳ này.",
    "Mình học xong kỳ trước nên để lại. Sách đủ chương, không thiếu trang, gáy còn chắc.",
    "Sách có ghi chú vài trang đầu, còn lại sạch. Giá đã mềm cho bạn nào cần gấp trước kỳ thi.",
    "Mua đầu kỳ nhưng chuyển lớp nên ít dùng. Nhận sách kiểm tra thoải mái trước khi trả tiền.",
    "Sách cũ theo thời gian, giấy hơi ngả vàng nhưng chữ rõ, học tốt. Tặng kèm đề cương ôn tập in rời.",
    "Học xong môn này rồi, để lại cho bạn khóa sau. Giao nhận ở cổng trường giờ hành chính.",
    "Bản gốc, tem nhà xuất bản còn nguyên. Mình giữ sách kỹ, không gấp góc.",
]
CONDITIONS = [
    [("cover", "good"), ("spine", "firm"), ("pages", "clean"), ("handwriting", "none")],
    [("cover", "worn"), ("spine", "firm"), ("pages", "clean"), ("handwriting", "pencil")],
    [("cover", "good"), ("spine", "loose"), ("pages", "yellowed"), ("handwriting", "none")],
    [("cover", "worn"), ("spine", "loose"), ("pages", "yellowed"), ("handwriting", "pen")],
]
AREAS = ["Thư viện cơ sở chính", "Cổng chính An Dương Vương", "Khu tự học dãy B",
         "Sảnh nhà thi đấu", "Căng tin cơ sở chính"]


def call(method, path, token=None, body=None, headers=None):
    req = urllib.request.Request(
        BASE + path, method=method,
        data=json.dumps(body).encode() if body is not None else None,
        headers={"Content-Type": "application/json",
                 **({"Authorization": "Bearer " + token} if token else {}),
                 **(headers or {})})
    try:
        with urllib.request.urlopen(req) as resp:
            return resp.status, json.loads(resp.read() or b"{}")
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read() or b"{}")


def ensure_user(local, name):
    email = f"{local}@hcmue.edu.vn"
    status, body = call("POST", "/auth/login", body={"email": email, "password": PASSWORD})
    if status == 200:
        return body["data"]
    status, body = call("POST", "/auth/register",
                        body={"email": email, "password": PASSWORD, "displayName": name})
    assert status == 201, (email, status, body)
    return body["data"]


def catalog_picks():
    """Học phần thật có sách chuẩn trong danh mục, trải nhiều khoa."""
    picks = []
    # Môn demo chính của khoa CNTT luôn đứng đầu.
    for code in ["COMP1084", "COMP1018", "COMP1011", "COMP1013", "COMP1020"]:
        picks.append(("FIT", code))
    for faculty in ["FIT", "TOAN", "VAN", "ANH", "TLH", "KHGD", "DIA", "SU",
                    "LY", "HOA", "SINH", "GDTH", "GDMN", "GDCT"]:
        status, body = call("GET", f"/faculties/{faculty}/courses")
        if status != 200:
            continue
        with_books = [c for c in body["data"] if c.get("bookCount", 0) > 0]
        for course in with_books[:4]:
            if (faculty, course["code"]) not in picks:
                picks.append((faculty, course["code"]))
    resolved = []
    for faculty, code in picks:
        status, body = call("GET", f"/universities/hcmue/courses/{code}/books")
        if status != 200 or not body["data"]:
            continue
        book = body["data"][0]
        resolved.append({"faculty": faculty, "code": code, "bookId": book["id"],
                         "title": book["title"], "author": book.get("author") or "Nhiều tác giả"})
    return resolved


def create_listing(token, pick, index, type_):
    grade = GRADES[index % len(GRADES)]
    price = 0
    if type_ == "SELL":
        base = [45000, 60000, 75000, 90000, 110000, 135000, 160000][index % 7]
        price = int(base * (1.0 if grade == "LIKE_NEW" else 0.8 if grade == "GOOD" else 0.55))
        price = round(price, -3)
    body = {
        "bookId": pick["bookId"], "type": type_, "title": pick["title"],
        "author": pick["author"][:200], "courseCodes": [pick["code"]],
        "priceVnd": price, "conditionGrade": grade, "originality": "ORIGINAL",
        "acceptCash": True, "acceptTransfer": index % 3 != 0,
        "campusArea": AREAS[index % len(AREAS)],
        "note": NOTES[index % len(NOTES)],
        "conditionItems": [{"itemCode": c, "valueCode": v}
                           for c, v in CONDITIONS[index % len(CONDITIONS)]],
    }
    status, resp = call("POST", "/listings", token, body)
    assert status == 201, (pick, status, resp)
    return resp["data"]["id"]


def order_flow(buyer, seller, listing_id, key, method="CASH", complete=False,
               accept=True, top_up=0, offered=None):
    payload = {"listingId": listing_id, "paymentMethod": method}
    if offered:
        payload["offeredListingId"] = offered
        payload["topUpVnd"] = top_up
    status, body = call("POST", "/orders", buyer["accessToken"], payload,
                        {"Idempotency-Key": key})
    assert status == 201, (key, status, body)
    order_id = body["data"]["id"]
    if not accept:
        return order_id, "REQUESTED"
    status, body = call("POST", f"/orders/{order_id}/accept", seller["accessToken"], {})
    assert status == 200, (key, status, body)
    state = body["data"]["status"]
    if complete:
        if state == "AWAITING_PAYMENT":
            call("POST", f"/orders/{order_id}/report-paid", buyer["accessToken"])
            call("POST", f"/orders/{order_id}/confirm-received", seller["accessToken"])
        call("POST", f"/orders/{order_id}/confirm-handover", buyer["accessToken"])
        call("POST", f"/orders/{order_id}/confirm-handover", seller["accessToken"])
        _st, timeline = call("GET", f"/orders/{order_id}/timeline", buyer["accessToken"])
        state = timeline["data"][-1]["status"]
    return order_id, state


def rate(token, order_id, stars, comment):
    status, body = call("POST", f"/orders/{order_id}/rating", token,
                        {"stars": stars, "comment": comment})
    assert status in (200, 201), (order_id, status, body)


def main():
    users = {}
    for local, name, _faculty in USERS:
        users[local] = ensure_user(local, name)
    ensure_user(*ADMIN)

    # Chống nhân đôi: tài khoản demo chính đã có tin thì bộ dữ liệu đã chạy.
    status, body = call("GET", "/me/listings", users[MAIN_SELLER]["accessToken"])
    existing = body.get("data", []) if status == 200 else []
    if len(existing) >= 5:
        print(f"Bộ dữ liệu demo đã có sẵn ({len(existing)} tin của tài khoản demo chính), "
              "không tạo thêm.")
        return

    for i, (local, _name, _f) in enumerate(USERS):
        call("PUT", "/me/contact", users[local]["accessToken"],
             {"contactText": f"Zalo demo 09{i:02d} 000 0{i:02d} — nhắn trước khi gặp nhận sách"})

    picks = catalog_picks()
    assert len(picks) >= 30, f"Danh mục chỉ trả {len(picks)} học phần có sách"
    locals_ = [u[0] for u in USERS]
    listings = []  # (listing_id, seller_local, type, pick)
    # 52 tin: bán là chính, xen đổi và tặng; tài khoản demo chính có nhiều tin.
    plan = []
    for i in range(52):
        # 12 tin đầu dồn vào môn demo chính của CNTT (COMP1084, COMP1018...).
        pick = picks[i % 5] if i < 12 else picks[i % len(picks)]
        seller = MAIN_SELLER if i % 6 == 0 else locals_[i % len(locals_)]
        type_ = "EXCHANGE" if i % 7 == 3 else "GIFT" if i % 9 == 5 else "SELL"
        plan.append((seller, pick, type_))
    for i, (seller, pick, type_) in enumerate(plan):
        listing_id = create_listing(users[seller]["accessToken"], pick, i, type_)
        listings.append((listing_id, seller, type_, pick))

    sellable = [l for l in listings if l[2] == "SELL"]
    completed = 0
    used_listings = set()
    # 10 giao dịch hoàn tất kèm đánh giá hai chiều, đi đủ máy trạng thái.
    for n in range(10):
        listing_id, seller, _t, _p = sellable[n * 3]
        used_listings.add(listing_id)
        buyer_local = MAIN_BUYER if n < 3 else locals_[(n * 5 + 2) % len(locals_)]
        if buyer_local == seller:
            buyer_local = locals_[(n * 5 + 3) % len(locals_)]
        method = "BANK_TRANSFER" if n % 3 == 1 else "CASH"
        order_id, state = order_flow(users[buyer_local], users[seller], listing_id,
                                     f"demo-seed-complete-{n}", method, complete=True)
        assert state == "COMPLETED", (n, state)
        rate(users[buyer_local]["accessToken"], order_id, 5 if n % 4 else 4,
             "Sách đúng mô tả, bạn bán nhiệt tình, gặp nhận nhanh.")
        rate(users[seller]["accessToken"], order_id, 5,
             "Bạn mua đúng hẹn, trao đổi lịch sự.")
        completed += 1

    # Đơn đang mở ở nhiều trạng thái cho trang tài khoản và thông báo.
    open_states = []
    # Chờ duyệt: người mua demo gửi yêu cầu tới tin của người khác.
    target = next(l for l in sellable[30:] if l[1] != MAIN_BUYER and l[0] not in used_listings)
    open_states.append(order_flow(users[MAIN_BUYER], users[target[1]], target[0],
                                  "demo-seed-pending-1", accept=False)[1])
    # Chờ duyệt đến tin của người bán demo chính.
    mine = next(l for l in sellable if l[1] == MAIN_SELLER and l[0] not in used_listings)
    open_states.append(order_flow(users[locals_[4]], users[MAIN_SELLER], mine[0],
                                  "demo-seed-pending-2", accept=False)[1])
    # Chờ thanh toán: chuyển khoản đã duyệt.
    target = next(l for l in sellable[32:] if l[1] != MAIN_BUYER and l[0] not in used_listings)
    open_states.append(order_flow(users[MAIN_BUYER], users[target[1]], target[0],
                                  "demo-seed-awaiting-pay", "BANK_TRANSFER")[1])
    # Chờ bàn giao: tiền mặt đã duyệt, đến tin người bán demo chính.
    mine2 = [l for l in sellable if l[1] == MAIN_SELLER and l[0] not in used_listings][1]
    open_states.append(order_flow(users[locals_[5]], users[MAIN_SELLER], mine2[0],
                                  "demo-seed-awaiting-handover", "CASH")[1])

    by_type = {}
    for _id, _s, t, _p in listings:
        by_type[t] = by_type.get(t, 0) + 1
    faculties = sorted({p["faculty"] for _i, _s, _t, p in listings})
    print(json.dumps({
        "users": len(USERS), "listings": len(listings), "byType": by_type,
        "facultiesWithListings": faculties, "completedOrders": completed,
        "openOrderStates": open_states,
        "mainSeller": f"{MAIN_SELLER}@hcmue.edu.vn",
        "mainBuyer": f"{MAIN_BUYER}@hcmue.edu.vn",
        "admin": f"{ADMIN[0]}@hcmue.edu.vn", "password": PASSWORD,
    }, ensure_ascii=False, indent=1))


if __name__ == "__main__":
    main()
