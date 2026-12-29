import unittest
from preview import preview, DEMO


class PreviewTests(unittest.TestCase):
    hosts = ['ui-test.onrender.com', 'api-test.onrender.com', 'ai-test.onrender.com',
             'ep-example.region.aws.neon.tech']

    def test_wiring(self):
        config = preview(*self.hosts)
        self.assertEqual(config['frontend'], {'VITE_USE_MOCKS': 'false',
                         'VITE_API_BASE_URL': 'https://api-test.onrender.com/api'})
        self.assertEqual(config['backend']['APP_CORS_ALLOWED_ORIGINS'], 'https://' + self.hosts[0])
        self.assertEqual(config['backend']['RAKTSETU_AI_SERVICE_BASEURL'], 'https://' + self.hosts[2])
        self.assertFalse(any(k.startswith('DB_') for k in config['ai-service']))
        for service in ('backend', 'ai-service'):
            self.assertEqual(config[service]['RAKTSETU_MODEL_ACTIVATION'], 'false')
            self.assertEqual(config[service]['RAKTSETU_OPERATIONAL_TRAINING'], 'false')

    def test_rejects_demo_and_collisions(self):
        for pos in range(3):
            for host in [self.hosts[(pos+1)%3], 'localhost', *[d+'.onrender.com' for d in DEMO]]:
                values = self.hosts.copy()
                values[pos] = host
                with self.assertRaises(ValueError):
                    preview(*values)

    def test_rejects_database_urls(self):
        for host in ('ep-test-pooler.aws.neon.tech', 'postgresql://example', 'ep-test.aws.neon.tech/demo'):
            with self.assertRaises(ValueError):
                preview(*self.hosts[:3], host)


if __name__ == '__main__':
    unittest.main()
