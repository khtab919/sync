import os, secrets, hashlib, uuid
from contextlib import asynccontextmanager
from fastapi import FastAPI, HTTPException, Header, Depends, Request
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field
from psycopg_pool import ConnectionPool
from psycopg.errors import UniqueViolation
from argon2 import PasswordHasher
from argon2.exceptions import VerificationError

pool = ConnectionPool(os.environ["DATABASE_URL"], min_size=1, max_size=10, open=False)
ph = PasswordHasher()

@asynccontextmanager
async def lifespan(app):
    pool.open(wait=True)
    with pool.connection() as c:
        c.execute("""CREATE TABLE IF NOT EXISTS accounts (
            id uuid PRIMARY KEY, email text UNIQUE NOT NULL, username text UNIQUE NOT NULL,
            display_name text NOT NULL, password_hash text NOT NULL,
            role text NOT NULL DEFAULT 'customer', level integer NOT NULL DEFAULT 1,
            created_at timestamptz NOT NULL DEFAULT now());
            CREATE TABLE IF NOT EXISTS wallets (
            account_id uuid PRIMARY KEY REFERENCES accounts(id), coins bigint NOT NULL DEFAULT 0 CHECK(coins >= 0));
            CREATE TABLE IF NOT EXISTS sessions (
            token_hash text PRIMARY KEY, account_id uuid NOT NULL REFERENCES accounts(id),
            expires_at timestamptz NOT NULL DEFAULT now() + interval '7 days');""")
    yield
    pool.close()

app = FastAPI(lifespan=lifespan)

class Registration(BaseModel):
    email: str = Field(min_length=3,max_length=254)
    username: str = Field(min_length=3,max_length=32,pattern=r"^[a-zA-Z0-9_]+$")
    display_name: str = Field(min_length=1,max_length=80)
    password: str = Field(min_length=12,max_length=128)

class Login(BaseModel):
    email: str = Field(max_length=254)
    password: str = Field(max_length=128)

def session(c, uid):
    token = secrets.token_urlsafe(32)
    c.execute("INSERT INTO sessions(token_hash,account_id) VALUES (%s,%s)",(hashlib.sha256(token.encode()).hexdigest(),uid))
    return token

@app.get("/health")
def health():
    with pool.connection() as c:
        c.execute("SELECT 1")
    return {"status":"ok"}

class RegistrationPaused(Exception):
    pass

def require_registration_open():
    # Fail closed except an explicit deployment operator decision to reopen.
    if os.environ.get("RELAXIA_REGISTRATION_PAUSED", "1") != "0":
        raise RegistrationPaused()

@app.exception_handler(RegistrationPaused)
async def registration_paused_response(request: Request, exc: RegistrationPaused):
    return JSONResponse(status_code=503, content={
        "error": "registration_paused",
        "message": "إنشاء حساب جديد متوقف مؤقتًا. يمكنك تسجيل الدخول إلى حسابك الحالي."
    })

@app.post("/api/register",status_code=201,dependencies=[Depends(require_registration_open)])
def register(body: Registration):
    email=body.email.strip().lower()
    if email.count("@") != 1 or not all(email.split("@")):
        raise HTTPException(422,"Invalid email")
    uid=uuid.uuid4()
    hashed=ph.hash(body.password)
    try:
        with pool.connection() as c:
            c.execute("INSERT INTO accounts(id,email,username,display_name,password_hash) VALUES (%s,%s,%s,%s,%s)",(uid,email,body.username.lower(),body.display_name,hashed))
            c.execute("INSERT INTO wallets(account_id) VALUES (%s)",(uid,))
            token=session(c,uid)
    except UniqueViolation:
        raise HTTPException(409,"Account already exists")
    return {"id":str(uid),"coins":0,"token":token}

@app.post("/api/login")
def login(body: Login):
    with pool.connection() as c:
        row=c.execute("SELECT id,password_hash FROM accounts WHERE email=%s",(body.email.strip().lower(),)).fetchone()
        if not row:
            raise HTTPException(401,"Invalid credentials")
        try:
            ph.verify(row[1],body.password)
        except VerificationError:
            raise HTTPException(401,"Invalid credentials")
        return {"token":session(c,row[0])}

@app.get("/api/me")
def me(authorization: str = Header(default="")):
    if not authorization.startswith("Bearer "):
        raise HTTPException(401,"Unauthorized")
    digest=hashlib.sha256(authorization[7:].encode()).hexdigest()
    with pool.connection() as c:
        row=c.execute("""SELECT a.id,a.username,a.display_name,a.role,a.level,w.coins
        FROM sessions s JOIN accounts a ON a.id=s.account_id JOIN wallets w ON w.account_id=a.id
        WHERE s.token_hash=%s AND s.expires_at>now()""",(digest,)).fetchone()
    if not row:
        raise HTTPException(401,"Unauthorized")
    return dict(zip(("id","username","display_name","role","level","coins"),row))
