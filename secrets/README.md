# secrets/

Local secrets for the Docker stack. Everything in this folder except this README is git-ignored.
docker-compose mounts the folder read-only into the API container at `/run/secrets/lostnfound`.

| File | What | Where to get it |
| :--- | :--- | :--- |
| `fcm-service-account.json` | Firebase service-account key; lets the API send push notifications (decision 0017) | Firebase console > Project settings > Service accounts > Generate new private key |

Treat the key like a password: don't paste it anywhere, don't email it, and if it leaks,
delete it in Google Cloud console > IAM > Service accounts > Keys and generate a new one.
Without it the API still runs, with notifications off.
