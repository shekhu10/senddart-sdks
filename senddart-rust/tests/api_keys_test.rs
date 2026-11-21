//! Tests for `api_keys.create` / `update` / `remove` — a full-access key may
//! write keys; a sending-access key gets `401 restricted_api_key`.

mod common;

use common::{assert_line, body_of, client, stub};
use senddart::{ApiKeyPermission, CreateApiKeyOptions, UpdateApiKeyOptions};
use serde_json::json;

#[tokio::test]
async fn api_keys_create_update_remove_and_restricted_key() {
    let (url, h) = stub(
        201,
        r#"{"id":"7","object":"api_key","token":"mb_secret_full","domain_id":"dom_1","domain_ids":["dom_1"]}"#,
        "",
    );
    let key = client(url)
        .api_keys
        .create(
            CreateApiKeyOptions::new("Production")
                .with_permission(ApiKeyPermission::SendingAccess)
                .with_domain_ids(["dom_1"]),
        )
        .await
        .unwrap();
    assert_eq!(
        (key.id.as_str(), key.token.as_str()),
        ("7", "mb_secret_full")
    );
    let req = h.join().unwrap();
    assert_line(&req, "POST /api-keys");
    assert_eq!(
        body_of(&req),
        json!({"name":"Production","permission":"sending_access","domain_ids":["dom_1"]})
    );

    let (url, h) = stub(
        200,
        r#"{"id":"7","object":"api_key","name":"CI","token":"mb_ab12","permission":"full_access","domain_id":null,"domain_ids":null,"created_at":"x","last_used_at":null,"total_uses":3,"created_by":null}"#,
        "",
    );
    let updated = client(url)
        .api_keys
        .update(
            "7",
            UpdateApiKeyOptions::new()
                .with_name("CI")
                .with_permission(ApiKeyPermission::FullAccess),
        )
        .await
        .unwrap();
    assert_eq!(
        (updated.permission, updated.total_uses),
        (ApiKeyPermission::FullAccess, Some(3))
    );
    let req = h.join().unwrap();
    assert_line(&req, "PATCH /api-keys/7");
    assert_eq!(
        body_of(&req),
        json!({"name":"CI","permission":"full_access"})
    );

    let (url, h) = stub(200, r#"{"object":"api_key","id":"7","deleted":true}"#, "");
    assert!(client(url).api_keys.remove("7").await.unwrap().deleted);
    assert_line(&h.join().unwrap(), "DELETE /api-keys/7");

    let (url, _h) = stub(
        401,
        r#"{"statusCode":401,"name":"restricted_api_key","message":"This API key is restricted to only send emails."}"#,
        "",
    );
    let err = client(url)
        .api_keys
        .create(CreateApiKeyOptions::new("x"))
        .await
        .expect_err("a sending key is refused");
    let api = err.api().expect("an API error");
    assert_eq!(
        (api.status_code, api.name.as_str()),
        (401, "restricted_api_key")
    );
}
