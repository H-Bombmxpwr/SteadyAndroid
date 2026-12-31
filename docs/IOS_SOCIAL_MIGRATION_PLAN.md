# iPhone and Android Friends

Done differently from the Firebase plan that used to be here. Both apps now use Steady's own server (the private SteadyServer repo), which carries messages it can't read. Firebase is only used to wake Android phones.

iPhone friends move over by themselves: an updated iPhone puts its server ID and keys in the profile its friends already read in iCloud, and two updated phones find each other that way. Friends who haven't updated stay on iCloud for one release. Android phones and iPhones still on iCloud don't see each other.
