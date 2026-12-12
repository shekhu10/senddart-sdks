//! Shared fields and builders for related request shapes.

macro_rules! inbox_message {
    ($(#[$attr:meta])* $name:ident { $($recipients:tt)* } { $($extras:tt)* }) => {
        $(#[$attr])*
        pub struct $name {
            $($recipients)*
            #[serde(skip_serializing_if = "Option::is_none")]
            pub cc: Option<Vec<String>>,
            #[serde(skip_serializing_if = "Option::is_none")]
            pub bcc: Option<Vec<String>>,
            #[serde(skip_serializing_if = "Option::is_none")]
            pub subject: Option<String>,
            #[serde(skip_serializing_if = "Option::is_none")]
            pub html: Option<String>,
            #[serde(skip_serializing_if = "Option::is_none")]
            pub text: Option<String>,
            $($extras)*
        }
    };
}
pub(super) use inbox_message;

macro_rules! text_setter {
    ($method:ident, $field:ident) => {
        pub fn $method(mut self, value: impl Into<String>) -> Self {
            self.$field = Some(value.into());
            self
        }
    };
}
pub(super) use text_setter;

macro_rules! addresses_setter {
    ($method:ident, $field:ident) => {
        pub fn $method(mut self, values: impl IntoIterator<Item = impl Into<String>>) -> Self {
            self.$field = Some(values.into_iter().map(Into::into).collect());
            self
        }
    };
}
pub(super) use addresses_setter;
