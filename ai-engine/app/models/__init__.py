"""Giao diện plugin model (WeatherModel). Không có model nào được đóng gói sẵn: chưa triển khai model thì engine trả 503."""

from app.models.base import ModelMeta, WeatherModel

__all__ = ["ModelMeta", "WeatherModel"]
