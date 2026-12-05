from .settings import *

SECURE_REDIRECT_EXEMPT = [r'^health/$']
MIDDLEWARE.insert(1, 'whitenoise.middleware.WhiteNoiseMiddleware')
