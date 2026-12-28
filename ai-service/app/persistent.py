"""Run the docs-free, fixture-enabled API under the local supervisor."""
import asyncio
import os
from pathlib import Path

from uvicorn import Config, Server

from app.fixture_api import create_app

app = create_app()


async def serve():
    server = Server(Config(app, host="127.0.0.1",
                           port=int(os.environ["RAKTSETU_PERSISTENT_AI_PORT"]),
                           access_log=False, timeout_graceful_shutdown=5))
    stop_file = Path(os.environ["RAKTSETU_PERSISTENT_STOP_FILE"])

    async def watch():
        while not stop_file.is_file():
            await asyncio.sleep(.2)
        server.should_exit = True

    observer = asyncio.create_task(watch())
    try:
        await server.serve()
    finally:
        observer.cancel()


if __name__ == "__main__":
    asyncio.run(serve())
