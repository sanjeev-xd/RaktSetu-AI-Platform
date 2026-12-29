"""Compose the authenticated fixture API independently of local demo docs."""
from fastapi import FastAPI
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from fastapi import Depends, Response
from app.api.routes.phase_i import router

def pilot_marker(response: Response):
    response.headers["X-RaktSetu-AI-Mode"] = "pilot-synthetic-v1"


def create_app(*, demo_docs: bool = False, pilot: bool = False):
    if pilot:
        if demo_docs:
            raise ValueError("Pilot documentation is disabled")
        from app.api.routes.health import router as health
        from app.errors import install_error_handlers
        app = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)
        install_error_handlers(app)
        app.include_router(health)
        app.include_router(router, dependencies=[Depends(pilot_marker)])
    else:
        from app.main import create_app as legacy_app
        app = legacy_app()
        app.include_router(router)
    if demo_docs:
        # Docs enabled only on the explicitly selected demo entrypoint.
        from fastapi.openapi.docs import get_swagger_ui_html
        @app.get('/openapi.json', include_in_schema=False)
        def schema():
            return app.openapi()
        @app.get('/docs', include_in_schema=False)
        def docs():
            return get_swagger_ui_html(openapi_url='/openapi.json', title='RaktSetu synthetic demo')
    original = app.exception_handlers[RequestValidationError]
    @app.exception_handler(RequestValidationError)
    async def validation(request, exc):
        if request.url.path.startswith('/api/v1/'):
            return JSONResponse(status_code=422, content={'error':{'code':'VALIDATION_ERROR','message':'Invalid synthetic fixture request.'}})
        return await original(request, exc)
    return app
