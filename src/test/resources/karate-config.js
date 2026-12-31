function fn() {
  return {
    baseUrl: karate.properties['karate.baseUrl'] || 'http://localhost:8080',
    communityId: parseInt(karate.properties['karate.communityId'] || '1', 10),
    residentToken: karate.properties['karate.residentToken'] || '',
    adminToken: karate.properties['karate.adminToken'] || ''
  };
}
