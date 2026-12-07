from fastapi import FastAPI

from app.api.routes.health import router as health_router
from app.api.routes.model_info import router as model_info_router
from app.api.routes.predictions import router as predictions_router
from app.errors import install_error_handlers


def create_app() -> FastAPI:
    app = FastAPI(
        title="RaktSetu AI Service",
        version="0.1.0",
        docs_url=None,
        redoc_url=None,
        openapi_url=None,
    )
    install_error_handlers(app)
    app.include_router(health_router)
    app.include_router(model_info_router)
    app.include_router(predictions_router)
    return app


app = create_app()
