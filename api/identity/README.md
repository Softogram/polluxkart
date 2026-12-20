# identity

Who a shopper or an admin is: accounts, sign-in, sessions and addresses. So far only new accounts are built (#91).

What this service owns, promises and refuses is described in [docs/services/identity/](../../docs/services/identity/README.md).

`src/main/resources/common-passwords.txt.gz` holds about 38,000 passwords that people use most, which we refuse.
It comes from the public list of Mark Burnett in [SecLists](https://github.com/danielmiessler/SecLists) (MIT licence), in small letters, without those shorter than 8 characters.
To read it: `gunzip -c src/main/resources/common-passwords.txt.gz | head`.
