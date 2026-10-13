package com.jixue.backend.auth;

public class AuthDto {
    public record LoginReq(String account, String password, String role) {}
    public record UserDto(String id, String name, String role, String avatar, String account) {}
    public record LoginResp(String token, String refreshToken, UserDto user) {}
    public record RefreshReq(String refreshToken) {}
    public record RefreshResp(String token, String refreshToken) {}
}
