from django.conf import settings
from django.db import models


class PhotoLike(models.Model):
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE)
    post = models.ForeignKey('core.PaidPost', on_delete=models.CASCADE)

    class Meta:
        constraints = [models.UniqueConstraint(fields=['post', 'user'], name='unique_photo_like')]
