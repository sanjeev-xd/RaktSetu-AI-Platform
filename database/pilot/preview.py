"""Print a non-deployable pilot wiring plan. Accept hostnames only, never secrets."""
import argparse
import json
import re

DEMO = {'raktsetu-frontend-vnwf', 'raktsetu-ai-platform', 'raktsetu-ai-2aoy'}


def preview(ui, api, ai, neon):
    hosts = (ui, api, ai)
    if len(set(hosts)) != 3 or any(
        not re.fullmatch(r'[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.onrender\.com', h)
        or h.split('.')[0] in DEMO for h in hosts
    ):
        raise ValueError('Use three different dedicated Render hostnames')
    if not re.fullmatch(r'ep-[a-z0-9-]+(?:\.[a-z0-9-]+)+\.neon\.tech', neon) or '-pooler.' in neon:
        raise ValueError('Use a direct Neon hostname only')
    policy = dict(RAKTSETU_DEPLOYMENT_MODE='pilot', RAKTSETU_AI_POLICY='synthetic-only',
                  RAKTSETU_MODEL_ACTIVATION='false', RAKTSETU_OPERATIONAL_TRAINING='false')
    return {
        'status': 'Locked preview. Independently verify ownership, isolation and TLS.',
        'frontend': dict(VITE_API_BASE_URL=f'https://{api}/api', VITE_USE_MOCKS='false'),
        'backend': dict(policy, DB_URL=f'jdbc:postgresql://{neon}:5432/raktsetu_pilot',
                        DB_USERNAME='raktsetu_pilot_app', RAKTSETU_ACCESS_POLICY='invite-only',
                        APP_CORS_ALLOWED_ORIGINS=f'https://{ui}',
                        RAKTSETU_AI_SERVICE_BASEURL=f'https://{ai}'),
        'ai-service': dict(policy, RAKTSETU_AI_DEMO_DOCS='false', RAKTSETU_AI_SYNTHETIC_ROUTES='true'),
        'missing_backend_secrets': ['DB_PASSWORD', 'JWT_SECRET_BASE64',
                                    'APP_ASSISTANCE_CONTACT_KEY', 'APP_ASSISTANCE_TRACKING_KEYS'],
        'missing_backend_and_ai_secret': 'RAKTSETU_AI_SERVICE_TOKEN',
    }


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('ui', 'api', 'ai', 'neon'):
        parser.add_argument('--' + name, required=True)
    try:
        print(json.dumps(preview(**vars(parser.parse_args())), indent=2))
    except ValueError as error:
        parser.error(str(error))
