"""Compose the authenticated fixture API independently of local demo docs."""
from fastapi import FastAPI
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from app.main import create_app as legacy_app
from app.api.routes.phase_i import router

def create_app(*, demo_docs: bool = False):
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
