"""Makes a secret icon code for Overworld (Settings > Display > App icon > Have a code?).

    py -3.12 tools/make_icon_code.py all "Gaurav's own"            # every icon
    py -3.12 tools/make_icon_code.py gta5_3,rdr2_3 "Giveaway Jan"    # just these icons
    py -3.12 tools/make_icon_code.py --hash ABCD-EFGH-JKMN           # the hash of a code you have

Prints the code (keep it OUT of this public repo: it goes in the private codes file in
Ongoing Apps Assets) and the Kotlin line to add to IconCodes.CODES. The app keeps only the hash,
which can't be turned back into the code: 60 random bits, PBKDF2-SHA256 at 200,000 rounds.
For one-use giveaway codes, Google Play promo codes are better (Play Console > Promo codes).
"""
import hashlib, secrets, sys

ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"  # Crockford base32: no I, L, O, U
SALT = b"overworld-icon-codes-v1"
ROUNDS = 200_000

def normalize(code: str) -> str:
    s = "".join(ch for ch in code.upper() if ch.isalnum())
    return s.replace("O", "0").replace("I", "1").replace("L", "1")

def digest(code: str) -> str:
    return hashlib.pbkdf2_hmac("sha256", normalize(code).encode(), SALT, ROUNDS).hex()

if __name__ == "__main__":
    if sys.argv[1] == "--hash":
        print(digest(sys.argv[2])); sys.exit()
    reward, note = sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else ""
    raw = "".join(secrets.choice(ALPHABET) for _ in range(12))
    code = "-".join(raw[i:i + 4] for i in range(0, 12, 4))
    print("CODE:", code)
    print(f'      Code("{digest(code)}", "{"*" if reward == "all" else reward}"), // {note}')
