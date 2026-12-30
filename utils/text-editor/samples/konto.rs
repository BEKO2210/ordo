//! Ein kleines Konto
use std::fmt;

#[derive(Debug, Default)]
pub struct Konto<'a> {
    name: &'a str,
    buchungen: Vec<(String, i64)>,
}

impl<'a> Konto<'a> {
    // Nichts zu buchen
    pub fn buche(&mut self, text: &str, cent: i64) -> Result<(), String> {
        if cent == 0 {
            return Err(format!("{text} ohne Betrag {}", '('));
        }
        self.buchungen.push((text.to_owned(), cent));
        Ok(())
    }
}

impl fmt::Display for Konto<'_> {
    fn fmt(&self, f: &mut fmt::Formatter) -> fmt::Result {
        write!(f, "{}: {}", self.name, self.buchungen.iter().map(|b| b.1).sum::<i64>())
    }
}
