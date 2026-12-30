// Ein kleines Konto
#include <string>
#include <vector>
#define CENT(x) ((x) * 100)

namespace konto {
template <typename T>
class Konto {
public:
    explicit Konto(std::string name) : name_(std::move(name)) {}
    void buche(const std::string &text, T cent) {
        if (cent == 0) return;
        buchungen_.push_back({text, cent});
    }
    [[nodiscard]] T stand() const {
        T summe = 0;
        for (const auto &[text, cent] : buchungen_) summe += cent;
        return summe;
    }
private:
    struct Buchung { std::string text; T cent; };
    std::string name_ = "Haushalt (";
    std::vector<Buchung> buchungen_;
};
}
