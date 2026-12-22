#!/usr/bin/env python3
"""Seed nhu cau tim sach DEMO (du lieu mau, khong phai sinh vien that).

Dang nhu cau cho 4 tai khoan demo san co o mon COMP1018 de bang nhu cau
dat nguong toi thieu 3 va trinh dien duoc. Chay lai khong nhan doi:
nhu cau trung tra 409 va duoc bo qua.
"""
import json
import urllib.error
import urllib.request

API = "http://localhost:8081/api/v1"
DEMO_PASSWORD = "demo-studybooks-2026"
# Tai khoan demo tao boi tools/seed_demo.py (du lieu mau).
DEMO_EMAILS = [
    "minhanh.demo@hcmue.edu.vn",
    "quocbao.demo@hcmue.edu.vn",
]


def call(method, path, token=None, body=None):
    req = urllib.request.Request(
        API + path, method=method,
        data=json.dumps(body).encode() if body is not None else None,
        headers={"Content-Type": "application/json",
                 **({"Authorization": "Bearer " + token} if token else {})})
    try:
        with urllib.request.urlopen(req) as res:
            return res.status, json.load(res)
    except urllib.error.HTTPError as e:
        return e.code, json.load(e)


def main():
    # Lay danh sach tai khoan demo tu seed: dang ky them 2 tai khoan demo neu chua co.
    emails = list(DEMO_EMAILS)
    for name in ["wantdemo1", "wantdemo2"]:
        email = f"{name}.demo@hcmue.edu.vn"
        call("POST", "/auth/register", body={
            "email": email, "password": DEMO_PASSWORD,
            "displayName": f"Sinh vien demo {name}"})
        emails.append(email)
    created = skipped = 0
    for email in emails:
        status, body = call("POST", "/auth/login",
                            body={"email": email, "password": DEMO_PASSWORD})
        if status != 200:
            print("login fail", email, status)
            continue
        token = body["data"]["accessToken"]
        status, body = call("POST", "/me/wants", token, {
            "universityCode": "HCMUE", "courseCode": "COMP1018",
            "wantedType": "ANY", "maxPriceVnd": 150000,
            "note": "Nhu cau demo (du lieu mau) de trinh dien bang nhu cau.",
        })
        if status == 201:
            created += 1
        elif status == 409:
            skipped += 1
        else:
            print("want fail", email, status, body)
    print(f"demo wants created={created} skipped_existing={skipped}")
    status, body = call("GET", "/demand")
    print("demand board:", json.dumps(body.get("data"), ensure_ascii=False))


if __name__ == "__main__":
    main()
