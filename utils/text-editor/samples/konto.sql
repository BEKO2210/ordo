-- Ein kleines Konto
CREATE TABLE buchung (
  id INTEGER PRIMARY KEY,
  text VARCHAR(100) NOT NULL DEFAULT 'Milch',
  cent INTEGER CHECK (cent <> 0)
);
INSERT INTO buchung (text, cent) VALUES ('Milch (', -119);
SELECT text, SUM(cent) / 100.0 AS stand FROM buchung WHERE cent > 10 GROUP BY text;
