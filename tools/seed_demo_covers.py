#!/usr/bin/env python3
"""Gan anh bia mau minh hoa cho tin demo dang trong chua co anh.

Anh tao tai cho bang Pillow, ghi ro "Anh minh hoa - du lieu demo" tren anh va
danh dau is_illustration khi tai len. Chay lai khong nhan doi: tin da co anh
thi bo qua. Mat khau demo lay tu tools/seed_demo.py.
"""
import io
import json
import textwrap
import urllib.request
import urllib.error

from PIL import Image, ImageDraw, ImageFont

BASE = "http://localhost:8081/api/v1"
PASSWORD = "demo-studybooks-2026"
COLORS = [(13, 84, 92), (124, 92, 214), (180, 83, 9), (22, 101, 52), (29, 78, 216), (157, 23, 77)]


def call(method, path, token=None, body=None, raw=None, content_type=None):
    headers = {}
    data = raw
    if body is not None:
        data = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    if content_type:
        headers["Content-Type"] = content_type
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(BASE + path, method=method, data=data, headers=headers)
    try:
        with urllib.request.urlopen(req) as r:
            return r.status, json.loads(r.read() or b"{}")
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read() or b"{}")


def cover_png(title, seed):
    color = COLORS[seed % len(COLORS)]
    img = Image.new("RGB", (800, 600), color)
    draw = ImageDraw.Draw(img)
    draw.rectangle([40, 40, 760, 560], outline=(255, 255, 255), width=4)
    try:
        title_font = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", 44)
        small_font = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", 30)
    except OSError:
        title_font = small_font = ImageFont.load_default()
    lines = textwrap.wrap(title, width=24)[:5]
    y = 150
    for line in lines:
        draw.text((400, y), line, font=title_font, fill=(255, 255, 255), anchor="mm")
        y += 58
    draw.text((400, 500), "Ảnh minh họa · dữ liệu demo", font=small_font,
              fill=(255, 235, 180), anchor="mm")
    out = io.BytesIO()
    img.save(out, "PNG")
    return out.getvalue()


def upload(listing_id, token, png):
    boundary = "----studybooks-demo-cover"
    body = (
        f"--{boundary}\r\n"
        'Content-Disposition: form-data; name="files"; filename="bia-minh-hoa.png"\r\n'
        "Content-Type: image/png\r\n\r\n"
    ).encode() + png + f"\r\n--{boundary}--\r\n".encode()
    return call("POST", f"/me/listings/{listing_id}/images?illustration=true", token,
                raw=body, content_type=f"multipart/form-data; boundary={boundary}")


def main():
    # Lay danh sach tin dang trong kem chu tin tu tim kiem cong khai.
    items, page = [], 0
    while True:
        _, search = call("GET", f"/search?size=50&page={page}")
        batch = search["data"]
        items.extend(batch)
        if len(items) >= search["meta"]["total"] or not batch:
            break
        page += 1
    print("LISTINGS", len(items))
    tokens = {}
    attached = skipped = failed = 0
    for item in items:
        if item.get("coverImageUrl"):
            skipped += 1
            continue
        seller_id = item["sellerId"]
        # Dang nhap chu tin demo: email theo mau seed, tra tu bang users qua API khong co,
        # nen dung danh sach email demo da biet tu seed script neu co.
        email = DEMO_EMAILS.get(seller_id)
        if not email:
            failed += 1
            print("NO_EMAIL", seller_id, item["listingId"])
            continue
        if email not in tokens:
            code, login = call("POST", "/auth/login",
                               body={"email": email, "password": PASSWORD})
            if code != 200:
                failed += 1
                print("LOGIN_FAIL", email, code)
                continue
            tokens[email] = login["data"]["accessToken"]
        code, _ = upload(item["listingId"], tokens[email],
                         cover_png(item["title"], item["listingId"]))
        if code == 200:
            attached += 1
        else:
            failed += 1
            print("UPLOAD_FAIL", item["listingId"], code)
    print("ATTACHED", attached, "SKIPPED", skipped, "FAILED", failed)


def load_demo_emails():
    import subprocess
    out = subprocess.check_output(
        ["docker", "exec", "studybooks-pg", "psql", "-U", "postgres", "-d", "studybooks",
         "-t", "-A", "-F", ",", "-c",
         "SELECT id, email FROM users WHERE email LIKE '%.demo@%'"], text=True)
    emails = {}
    for line in out.strip().splitlines():
        uid, email = line.split(",", 1)
        emails[int(uid)] = email
    return emails


DEMO_EMAILS = load_demo_emails()

if __name__ == "__main__":
    main()
