from __future__ import annotations

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        env_file=(".env", "../.env"),
        env_file_encoding="utf-8",
        extra="ignore",
    )

    host: str = "0.0.0.0"
    port: int = 8000
    mock_enforce_sn: bool = False
    mock_expected_sn: str = "MOCK000000001"
    mock_portal_mac: str = "00:1A:79:00:00:01"
    mock_scale_mode: bool = False
    mock_disable_all_channels: bool = False
    mock_fail_channels_midway: bool = False
    mock_epg_timeout_or_huge: bool = False
    mock_token_expire_after: int = 0
    mock_create_link_error: str = ""
    mock_vod_is_series_mode: bool = False
    mock_redirect_handshake: bool = False


settings = Settings()
