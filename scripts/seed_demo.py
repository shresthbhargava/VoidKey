"""
Add the VoidKey demo form to YOUR account: an "Adverse Event Report (demo)" form with
3 questions, 7 sample answers (including one near-duplicate pair and one spam answer),
then run the duplicate & spam check so the flags are ready to review.

Usage (from the VoidKey-backend folder):
    python scripts/seed_demo.py                      # live site (voidkey-api.vercel.app)
    python scripts/seed_demo.py http://localhost:8081  # local backend

It asks for the email and password of an account you created with "Sign up"
(Google-only accounts have no password, so they can't be used here).
The password is typed into the terminal only and sent only to the VoidKey backend.
"""
import getpass
import json
import sys
import urllib.error
import urllib.request

API = (sys.argv[1] if len(sys.argv) > 1 else "https://voidkey-api.vercel.app").rstrip("/") + "/api"


def call(method, path, body=None, token=None):
    req = urllib.request.Request(API + path, method=method)
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    data = json.dumps(body).encode() if body is not None else None
    try:
        with urllib.request.urlopen(req, data, timeout=120) as r:
            raw = r.read()
            return json.loads(raw) if raw else None
    except urllib.error.HTTPError as e:
        detail = e.read().decode(errors="replace")[:300]
        sys.exit(f"{method} {path} failed with HTTP {e.code}: {detail}")


print(f"VoidKey backend: {API}")
print("(The first request can take ~15 seconds while the server wakes up.)\n")
email = input("Your VoidKey email: ").strip()
password = getpass.getpass("Your VoidKey password (hidden): ")
token = call("POST", "/auth/login", {"email": email, "password": password})["token"]
print("Logged in.")

form = call("POST", "/forms", {
    "title": "Adverse Event Report (demo)",
    "description": "Sample safety reports used to demo duplicate and junk detection.",
}, token)
form_id = form["id"]

question_ids = {}
for label, qtype in [("Patient age", "SHORT_TEXT"),
                     ("Suspect drug", "SHORT_TEXT"),
                     ("What happened? (event narrative)", "PARAGRAPH")]:
    q = call("POST", f"/forms/{form_id}/questions", {"type": qtype, "label": label, "required": True}, token)
    question_ids[label] = str(q["id"])
call("PATCH", f"/forms/{form_id}/publish", None, token)
print(f"Created and published form {form_id}.")

reports = [
    ("54", "Atorvastatin 20 mg", "Patient developed severe muscle pain and weakness two weeks after starting atorvastatin. CK levels were raised and the drug was stopped."),
    ("54", "Atorvastatin 20mg", "Patient developed severe muscle pain and weakness two weeks after starting atorvastatin, CK raised, drug stopped."),
    ("31", "Amoxicillin 500 mg", "Itchy red rash on arms and chest on day three of amoxicillin. Resolved after stopping the antibiotic and taking an antihistamine."),
    ("67", "Metformin 500 mg", "Nausea and diarrhoea during the first week of metformin, improved after the dose was taken with food."),
    ("45", "Lisinopril 10 mg", "Persistent dry cough starting one month after lisinopril was started. Switched to another blood pressure medicine."),
    ("29", "asdf", "free free free click here to win cash prize now buy cheap meds online free offer click here"),
    ("72", "Warfarin 5 mg", "Patient was admitted to hospital with a nose bleed that would not stop; INR was very high. Warfarin dose was held."),
]
for age, drug, story in reports:
    call("POST", f"/forms/{form_id}/submit", {"answers": {
        question_ids["Patient age"]: age,
        question_ids["Suspect drug"]: drug,
        question_ids["What happened? (event narrative)"]: story,
    }})
print(f"Added {len(reports)} sample answers.")

flags = call("POST", f"/forms/{form_id}/agent/analyze", None, token) or []
print(f"Duplicate & spam check found {len(flags)} thing(s) to review:")
for d in flags:
    kind = "possible duplicate" if d.get("actionType") == "SUGGEST_MERGE" else "looks like spam"
    print(f"  - {kind}: {str((d.get('targets') or [''])[0])[:70]}")
print("\nDone. Open the form from My forms and check the 'Duplicates & spam' tab.")
