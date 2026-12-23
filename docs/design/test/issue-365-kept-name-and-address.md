# E02-10, the kept name and address: test plan

Parent: [test plans](README.md) | Design: [../low-level/issue-365-kept-name-and-address.md](../low-level/issue-365-kept-name-and-address.md)

No request flow and no database write is new.

| # | What | Expected |
|---|---|---|
| T1 | `robots.txt` where the public address is the one of the setting | Search engines are let in, and the sitemap is named |
| T2 | The same on a laptop, on `staging.` and on `www.` of that address | Everything is forbidden |
| T3 | The API starts with the address of the setting as its public address | It starts, and uses it in links |
| T4 | `make ci`, with `shop-name` and the tests of the built website | No file writes the name or the address itself, and every link of the built website is right |

Not covered: that the domain answers. It has no DNS until the new AWS account holds it (#83).
