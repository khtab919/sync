import os
import unittest
import uuid
from unittest.mock import patch
from fastapi.testclient import TestClient
import main

class SecondaryRegistrationPauseTests(unittest.TestCase):
    def test_default_pause_and_explicit_reopen_preserve_existing_tables(self):
        assert os.environ["DATABASE_URL"].endswith("/relaxia_secondary_fixture")
        assert "localhost" in os.environ["DATABASE_URL"]
        with TestClient(main.app) as client:
            uid=uuid.uuid4()
            password="Synthetic-Only!832"
            with main.pool.connection() as db:
                db.execute("INSERT INTO accounts(id,email,username,display_name,password_hash) VALUES (%s,%s,%s,%s,%s)",(uid,"existing@example.invalid","fixture_existing","Fixture Existing",main.ph.hash(password)))
                db.execute("INSERT INTO wallets(account_id,coins) VALUES (%s,%s)",(uid,71))
            def totals():
                with main.pool.connection() as db:
                    return tuple(db.execute("SELECT count(*) FROM "+table).fetchone()[0] for table in ("accounts","wallets","sessions"))
            before=totals()
            payload={"email":"new@example.invalid","username":"fixture_new","display_name":"Fixture New","password":password}
            for mode in (None,"1","unexpected"):
                env=dict(os.environ)
                if mode is None: env.pop("RELAXIA_REGISTRATION_PAUSED",None)
                else: env["RELAXIA_REGISTRATION_PAUSED"]=mode
                with patch.dict(os.environ,env,clear=True):
                    for body in (payload,{}):
                        denied=client.post("/api/register",json=body)
                        self.assertEqual(denied.status_code,503)
                        self.assertEqual(denied.json()["error"],"registration_paused")
                        self.assertIn("متوقف مؤقتًا",denied.json()["message"])
                        self.assertEqual(totals(),before)
            with patch.dict(os.environ,{"RELAXIA_REGISTRATION_PAUSED":"1"}):
                login=client.post("/api/login",json={"email":"existing@example.invalid","password":password})
                self.assertEqual(login.status_code,200)
                self.assertEqual(client.get("/health").status_code,200)
                me=client.get("/api/me",headers={"Authorization":"Bearer "+login.json()["token"]})
                self.assertEqual(me.status_code,200)
                self.assertEqual(me.json()["coins"],71)
                self.assertEqual(totals(),(before[0],before[1],before[2]+1))
            with patch.dict(os.environ,{"RELAXIA_REGISTRATION_PAUSED":"0"}):
                created=client.post("/api/register",json=payload)
                self.assertEqual(created.status_code,201)
                self.assertEqual(totals(),(before[0]+1,before[1]+1,before[2]+2))
                self.assertEqual(client.get("/api/me",headers={"Authorization":"Bearer "+created.json()["token"]}).json()["coins"],0)

if __name__=="__main__":
    unittest.main()
